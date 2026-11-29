/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.monad;

import static com.github.tonivade.purefun.core.Function1.identity;
import static com.github.tonivade.purefun.core.Matcher1.always;
import static com.github.tonivade.purefun.core.Precondition.checkNonNull;

import com.github.tonivade.purefun.HigherKind;
import com.github.tonivade.purefun.Kind;
import com.github.tonivade.purefun.concurrent.Future;
import com.github.tonivade.purefun.concurrent.Promise;
import com.github.tonivade.purefun.core.CheckedRunnable;
import com.github.tonivade.purefun.core.Consumer1;
import com.github.tonivade.purefun.core.Effect;
import com.github.tonivade.purefun.core.Function1;
import com.github.tonivade.purefun.core.Function2;
import com.github.tonivade.purefun.core.PartialFunction1;
import com.github.tonivade.purefun.core.Producer;
import com.github.tonivade.purefun.core.Recoverable;
import com.github.tonivade.purefun.core.Tuple;
import com.github.tonivade.purefun.core.Tuple2;
import com.github.tonivade.purefun.core.Unit;
import com.github.tonivade.purefun.data.ImmutableList;
import com.github.tonivade.purefun.data.Sequence;
import com.github.tonivade.purefun.monad.IO.Frame.FinalizerFrame;
import com.github.tonivade.purefun.monad.IO.Frame.FlatMapFrame;
import com.github.tonivade.purefun.monad.IO.Frame.RecoverFrame;
import com.github.tonivade.purefun.type.Either;
import com.github.tonivade.purefun.type.Option;
import com.github.tonivade.purefun.type.Try;
import com.github.tonivade.purefun.typeclasses.Fiber;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

@HigherKind
public sealed interface IO<T> extends IOOf<T>, Effect<IO<?>, T>, Recoverable {

  IO<Unit> UNIT = pure(Unit.unit());

  sealed interface Frame {
    record FlatMapFrame(Function1<Object, IO<?>> mapper) implements Frame {}
    record RecoverFrame(PartialFunction1<Throwable, IO<?>> mapper) implements Frame {}
    record FinalizerFrame(IO<?> finalizer) implements Frame {}
  }

  default T unsafeRunSync() {
    return safeRunSync().getOrElseThrow();
  }

  @SuppressWarnings("unchecked")
  default Try<T> safeRunSync() {
    IO<?> current = this;
    Deque<Frame> stack = new ArrayDeque<>();

    while (true) {
      try {
        switch (current) {
          case null -> {
            return Try.failure(new NullPointerException());
          }

          case Pure<?> pure -> {
            boolean resumed = false;
            while(!resumed) {
              switch (stack.poll()) {
                case null -> {
                  return Try.success((T) pure.value);
                }
                case FlatMapFrame(var next) -> {
                  current = next.apply(pure.value);
                  resumed = true;
                }
                case FinalizerFrame(var finalizer) -> {
                  current = finalizer.andThen(pure(pure.value));
                  resumed = true;
                }
                case RecoverFrame recover -> {
                  // nothing to do: skip
                }
              }
            }
          }

          case Failure<?> failure -> {
            return sneakyThrow(failure.error);
          }

          case FlatMapped<?, ?> flatMapped -> {
            stack.push(new FlatMapFrame((Function1<Object, IO<?>>) flatMapped.next));
            current = IOOf.toIO(flatMapped.current);
          }

          case Recover<?> recover -> {
            stack.push(new RecoverFrame((PartialFunction1<Throwable, IO<?>>)recover.mapper));
            current = IOOf.toIO(recover.current);
          }

          case Suspend<?> suspend -> {
            current = IOOf.toIO(suspend.lazy.get());
          }

          case Async<?> async -> {
            var promise = Promise.make();
            // TODO: what to do with the returned program?
            async.callback.apply(promise::complete);
            current = promise.await().fold(IO::raiseError, IO::pure);
          }

          case Forked<?> forked -> {
            var future = Future.later(forked.executor, () -> forked.program.unsafeRunSync());
            current = pure(new IOFiber<>(future));
          }

          case Ensuring<?> ensuring -> {
            stack.push(new FinalizerFrame(IOOf.toIO(ensuring.finalizer)));
            current = IOOf.toIO(ensuring.current);
          }
        }
      } catch (Throwable t) {
        var resumed = false;
        while (!resumed) {
          switch (stack.poll()) {
            case null -> {
              return Try.failure(t);
            }
            case RecoverFrame(var mapper) when mapper.isDefinedAt(t) -> {
              current = new Suspend<>(() -> mapper.apply(t));
              resumed = true;
            }
            case FinalizerFrame(var finalizer) -> {
              current = finalizer.andThen(IO.raiseError(t));
              resumed = true;
            }
            case RecoverFrame recover -> {
              // nothing to do: skipped
            }
            case FlatMapFrame flatMap -> {
              // nothing to do: skipped
            }
          }
        }
      }
    }
  }

  @Override
  default <R> IO<R> map(Function1<? super T, ? extends R> map) {
    return flatMap(map.andThen(IO::pure));
  }

  @Override
  default <R> IO<R> flatMap(Function1<? super T, ? extends Kind<IO<?>, ? extends R>> map) {
    return new FlatMapped<>(this, map);
  }

  @Override
  default <R> IO<R> andThen(Kind<IO<?>, ? extends R> after) {
    return flatMap(ignore -> after);
  }

  @Override
  default <R> IO<R> ap(Kind<IO<?>, ? extends Function1<? super T, ? extends R>> apply) {
    return parMap2(Future.DEFAULT_EXECUTOR, this, apply, (v, a) -> a.apply(v));
  }

  default IO<Try<T>> attempt() {
    return map(Try::success).recover(Try::failure);
  }

  default IO<Either<Throwable, T>> either() {
    return attempt().map(Try::toEither);
  }

  default <L, R> IO<Either<L, R>> either(
      Function1<? super Throwable, ? extends L> mapError,
      Function1<? super T, ? extends R> mapper) {
    return either().map(either -> either.bimap(mapError, mapper));
  }

  default <R> IO<R> redeem(
      Function1<? super Throwable, ? extends R> mapError,
      Function1<? super T, ? extends R> mapper) {
    return attempt().map(result -> result.fold(mapError, mapper));
  }

  default <R> IO<R> redeemWith(
      Function1<? super Throwable, ? extends Kind<IO<?>, ? extends R>> mapError,
      Function1<? super T, ? extends Kind<IO<?>, ? extends R>> mapper) {
    return attempt().flatMap(result -> result.fold(mapError, mapper));
  }

  default IO<T> recover(Function1<? super Throwable, ? extends T> mapError) {
    return recoverWith(PartialFunction1.of(always(), mapError.andThen(IO::pure)));
  }

  default IO<T> ensuring(Kind<IO<?>, ?> finalizer) {
    return new Ensuring<>(this, finalizer);
  }

  @SuppressWarnings("unchecked")
  default <X extends Throwable> IO<T> recover(Class<X> type, Function1<? super X, ? extends T> function) {
    return recoverWith(PartialFunction1.of(error -> error.getClass().equals(type), t -> function.andThen(IO::pure).apply((X) t)));
  }

  default IO<T> recoverWith(PartialFunction1<? super Throwable, ? extends Kind<IO<?>, ? extends T>> mapper) {
    return new Recover<>(this, mapper.andThen(IOOf::toIO));
  }

  @Override
  default IO<Tuple2<Duration, T>> timed() {
    return IO.task(System::nanoTime).flatMap(
      start -> map(result -> Tuple.of(Duration.ofNanos(System.nanoTime() - start), result)));
  }

  default IO<Fiber<IO<?>, T>> fork() {
    return fork(Future.DEFAULT_EXECUTOR);
  }

  default IO<Fiber<IO<?>, T>> fork(Executor executor) {
    return new Forked<>(this, executor);
  }

  @Override
  default IO<T> timeout(Duration duration) {
    return timeout(Future.DEFAULT_EXECUTOR, duration);
  }

  default IO<T> timeout(Executor executor, Duration duration) {
    return racePair(executor, this, sleep(duration)).flatMap(either -> either.fold(
        ta -> ta.get2().cancel().fix(IOOf::toIO).map(x -> ta.get1()),
        tb -> tb.get1().cancel().fix(IOOf::toIO).flatMap(x -> IO.raiseError(new TimeoutException()))));
  }

  @Override
  default IO<T> repeat() {
    return repeat(1);
  }

  @Override
  default IO<T> repeat(int times) {
    return repeat(this, unit(), times);
  }

  @Override
  default IO<T> repeat(Duration delay) {
    return repeat(delay, 1);
  }

  @Override
  default IO<T> repeat(Duration delay, int times) {
    return repeat(this, sleep(delay), times);
  }

  @Override
  default IO<T> retry() {
    return retry(1);
  }

  @Override
  default IO<T> retry(int maxRetries) {
    return retry(this, unit(), maxRetries);
  }

  @Override
  default IO<T> retry(Duration delay) {
    return retry(delay, 1);
  }

  @Override
  default IO<T> retry(Duration delay, int maxRetries) {
    return retry(this, sleep(delay), maxRetries);
  }

  static <T> IO<T> pure(T value) {
    return new Pure<>(value);
  }

  static <A, B> IO<Either<A, B>> race(Kind<IO<?>, ? extends A> fa, Kind<IO<?>, ? extends B> fb) {
    return race(Future.DEFAULT_EXECUTOR, fa, fb);
  }

  static <A, B> IO<Either<A, B>> race(Executor executor, Kind<IO<?>, ? extends A> fa, Kind<IO<?>, ? extends B> fb) {
    return racePair(executor, fa, fb).flatMap(either -> either.fold(
        ta -> ta.get2().cancel().fix(IOOf::toIO).map(x -> Either.left(ta.get1())),
        tb -> tb.get1().cancel().fix(IOOf::toIO).map(x -> Either.right(tb.get2()))));
  }

  static <A, B> IO<Either<Tuple2<A, Fiber<IO<?>, B>>, Tuple2<Fiber<IO<?>, A>, B>>> racePair(
      Executor executor,
      Kind<IO<?>, ? extends A> fa,
      Kind<IO<?>, ? extends B> fb) {
    return map2(
        fa.fix(IOOf::<A>toIO).fork(executor),
        fb.fix(IOOf::<B>toIO).fork(executor),
        IOFiber::racePair)
        .flatMap(identity());
  }

  static <T> IO<T> raiseError(Throwable error) {
    return new Failure<>(error);
  }

  static <T> IO<T> delay(Duration delay, Producer<? extends T> lazy) {
    return sleep(delay).andThen(task(lazy));
  }

  static <T> IO<T> suspend(Producer<? extends Kind<IO<?>, ? extends T>> lazy) {
    return new Suspend<>(() -> lazy.get().fix(IOOf::toIO));
  }

  static <T, R> Function1<T, IO<R>> lift(Function1<T, R> task) {
    return task.andThen(IO::pure);
  }

  static <A, B> Function1<A, IO<B>> liftOption(Function1<? super A, ? extends Option<? extends B>> function) {
    return value -> fromOption(function.apply(value));
  }

  static <A, B> Function1<A, IO<B>> liftTry(Function1<? super A, ? extends Try<? extends B>> function) {
    return value -> fromTry(function.apply(value));
  }

  static <A, B> Function1<A, IO<B>> liftEither(Function1<? super A, ? extends Either<Throwable, ? extends B>> function) {
    return value -> fromEither(function.apply(value));
  }

  static <T> IO<T> fromOption(Option<? extends T> task) {
    return fromEither(task.toEither());
  }

  static <T> IO<T> fromTry(Try<? extends T> task) {
    return fromEither(task.toEither());
  }

  static <T> IO<T> fromEither(Either<Throwable, ? extends T> task) {
    return task.fold(IO::raiseError, IO::pure);
  }

  static <T> IO<T> fromPromise(Promise<? extends T> promise) {
    Consumer1<Consumer1<? super Try<? extends T>>> callback = promise::onComplete;
    return async(callback);
  }

  static <T> IO<T> fromCompletableFuture(CompletableFuture<? extends T> promise) {
    return fromPromise(Promise.from(promise));
  }

  static IO<Unit> sleep(Duration duration) {
    return sleep(Future.DEFAULT_EXECUTOR, duration);
  }

  static IO<Unit> sleep(Executor executor, Duration duration) {
    return cancellable(callback -> {
      Future<Unit> sleep = Future.sleep(executor, duration)
        .onComplete(result -> callback.accept(Try.success(Unit.unit())));
      return IO.exec(() -> sleep.cancel(true));
    });
  }

  static IO<Unit> exec(CheckedRunnable task) {
    return task(task.asProducer());
  }

  static <T> IO<T> task(Producer<? extends T> producer) {
    return suspend(producer.andThen(IO::pure));
  }

  static <T> IO<T> never() {
    return async(callback -> {});
  }

  static <T> IO<T> async(Consumer1<Consumer1<? super Try<? extends T>>> callback) {
    return cancellable(callback.asFunction().andThen(IO::pure));
  }

  static <T> IO<T> cancellable(Function1<Consumer1<? super Try<? extends T>>, Kind<IO<?>, Unit>> callback) {
    return new Async<>(callback);
  }

  static IO<Unit> unit() {
    return UNIT;
  }

  static <T, R> IO<R> bracket(
      Kind<IO<?>, ? extends T> acquire,
      Function1<? super T, ? extends Kind<IO<?>, ? extends R>> use,
      Function1<? super T, ? extends Kind<IO<?>, Unit>> release) {
    return IOOf.toIO(acquire).flatMap(resource -> {
      return use.andThen(IOOf::toIO).apply(resource)
          .ensuring(release.apply(resource));
    });
  }

  static <T, R> IO<R> bracket(
      Kind<IO<?>, ? extends T> acquire,
      Function1<? super T, ? extends Kind<IO<?>, ? extends R>> use,
      Consumer1<? super T> release) {
    return bracket(acquire, use, release.asFunction().andThen(IO::pure));
  }

  static <T extends AutoCloseable, R> IO<R> bracket(
      Kind<IO<?>, ? extends T> acquire,
      Function1<? super T, ? extends Kind<IO<?>, ? extends R>> use) {
    return bracket(acquire, use, AutoCloseable::close);
  }

  static IO<Unit> sequence(Sequence<? extends Kind<IO<?>, ?>> sequence) {
    Kind<IO<?>, ?> initial = IO.unit().kind();
    return sequence.foldLeft(initial,
        (Kind<IO<?>, ?> a, Kind<IO<?>, ?> b) -> a.fix(IOOf::toIO).andThen(b)).fix(IOOf::toIO).andThen(IO.unit());
  }

  static <A> IO<Sequence<A>> traverse(Sequence<? extends Kind<IO<?>, A>> sequence) {
    return sequence.foldLeft(pure(ImmutableList.empty()),
        (Kind<IO<?>, Sequence<A>> xs, Kind<IO<?>, A> a) -> map2(xs, a, Sequence::append));
  }

  static <A, B, C> IO<C> parMap2(
      Kind<IO<?>, ? extends A> fa,
      Kind<IO<?>, ? extends B> fb,
      Function2<? super A, ? super B, ? extends C> mapper) {
    return parMap2(Future.DEFAULT_EXECUTOR, fa, fb, mapper);
  }

  static <A, B, C> IO<C> parMap2(
      Executor executor,
      Kind<IO<?>, ? extends A> fa,
      Kind<IO<?>, ? extends B> fb,
      Function2<? super A, ? super B, ? extends C> mapper) {
    return map2(IOOf.toIO(fa).fork(executor), IOOf.toIO(fb).fork(executor), (f0, f1) -> {
      return IOFiber.joinAll(
          List.of(f0, f1),
          () -> Try.map2(IOFiber.toIO(f0).resultNow(), IOFiber.toIO(f1).resultNow(), mapper));
    }).flatMap(identity());
  }

  static <A, B> IO<Tuple2<A, B>> tuple(Kind<IO<?>, ? extends A> fa, Kind<IO<?>, ? extends B> fb) {
    return map2(fa, fb, Tuple::of);
  }

  static <A, B, C> IO<C> map2(
      Kind<IO<?>, ? extends A> fa,
      Kind<IO<?>, ? extends B> fb,
      Function2<? super A, ? super B, ? extends C> mapper) {
    return fa.fix(IOOf::toIO).flatMap(a -> fb.fix(IOOf::toIO).map(b -> mapper.apply(a, b)));
  }

  private static <T> IO<T> repeat(IO<T> self, IO<Unit> pause, int times) {
    return self.redeemWith(IO::raiseError, value -> {
      if (times > 0) {
        return pause.andThen(repeat(self, pause, times - 1));
      }
      return IO.pure(value);
    });
  }

  private static <T> IO<T> retry(IO<T> self, IO<Unit> pause, int maxRetries) {
    return self.redeemWith(error -> {
      if (maxRetries > 0) {
        return pause.andThen(retry(self, pause.repeat(), maxRetries - 1));
      }
      return IO.raiseError(error);
    }, IO::pure);
  }

  final class Pure<T> implements IO<T> {

    private final T value;

    private Pure(T value) {
      this.value = checkNonNull(value);
    }

    @Override
    public String toString() {
      return "Pure(" + value + ")";
    }
  }

  final class Failure<T> implements IO<T>, Recoverable {

    private final Throwable error;

    private Failure(Throwable error) {
      this.error = checkNonNull(error);
    }

    @Override
    public String toString() {
      return "Failure(" + error + ")";
    }
  }

  final class FlatMapped<T, R> implements IO<R> {

    private final Kind<IO<?>, ? extends T> current;
    private final Function1<? super T, ? extends Kind<IO<?>, ? extends R>> next;

    private FlatMapped(IO<? extends T> current,
                         Function1<? super T, ? extends Kind<IO<?>, ? extends R>> next) {
      this.current = checkNonNull(current);
      this.next = checkNonNull(next);
    }

    @Override
    public String toString() {
      return "FlatMapped(" + current + ", ?)";
    }
  }

  final class Async<T> implements IO<T> {

    private final Function1<Consumer1<? super Try<? extends T>>, Kind<IO<?>, Unit>> callback;

    private Async(Function1<Consumer1<? super Try<? extends T>>, Kind<IO<?>, Unit>> callback) {
      this.callback = checkNonNull(callback);
    }

    @Override
    public String toString() {
      return "Async(?)";
    }
  }

  final class Forked<T> implements IO<Fiber<IO<?>, T>> {

    private final IO<T> program;
    private final Executor executor;

    public Forked(IO<T> program, Executor executor) {
      this.program = checkNonNull(program);
      this.executor = checkNonNull(executor);
    }

    @Override
    public String toString() {
      return "Forked(?)";
    }
  }

  final class Suspend<T> implements IO<T> {

    private final Producer<? extends Kind<IO<?>, ? extends T>> lazy;

    private Suspend(Producer<? extends Kind<IO<?>, ? extends T>> lazy) {
      this.lazy = checkNonNull(lazy);
    }

    @Override
    public String toString() {
      return "Suspend(?)";
    }
  }

  final class Recover<T> implements IO<T> {

    private final Kind<IO<?>, T> current;
    private final PartialFunction1<? super Throwable, ? extends Kind<IO<?>, ? extends T>> mapper;

    private Recover(IO<T> current, PartialFunction1<? super Throwable, ? extends Kind<IO<?>, ? extends T>> mapper) {
      this.current = checkNonNull(current);
      this.mapper = checkNonNull(mapper);
    }

    @Override
    public String toString() {
      return "Recover(" + current + ", ?)";
    }
  }

  final class Ensuring<T> implements IO<T> {

    private final Kind<IO<?>, T> current;
    private final Kind<IO<?>, ?> finalizer;

    public Ensuring(Kind<IO<?>, T> current, Kind<IO<?>, ?> finalizer) {
      this.current = checkNonNull(current);
      this.finalizer = checkNonNull(finalizer);
    }

    @Override
    public String toString() {
      return "Ensuring(?, ?)";
    }
  }
}

final class IOFiber<T> implements Fiber<IO<?>, T> {

  private final Future<T> future;

  public IOFiber(Future<T> future) {
    this.future = checkNonNull(future);
  }

  @SuppressWarnings("unchecked")
  static <T> IOFiber<T> toIO(Fiber<IO<?>, ? extends T> fiber) {
    return (IOFiber<T>) fiber;
  }

  static <R> IO<R> joinAll(List<Fiber<IO<?>, ?>> fibers, Producer<? extends Try<R>> combine) {
    var futures = fibers.stream().map(IOFiber::toIO).map(fiber -> fiber.future).toList();
    return IO.fromPromise(allFailFast(futures))
        .andThen(IO.suspend(() -> IO.fromTry(combine.get())));
  }

  private static Promise<Unit> allFailFast(Collection<? extends Future<?>> futures) {
    var result = Promise.<Unit>make();
    if (futures.isEmpty()) {
      return result.succeeded(Unit.unit());
    }

    var remaining = new AtomicInteger(futures.size());
    for (var future : futures) {
      future.onComplete(t -> {
        if (t.isFailure()) {
          result.complete(Try.failure(t.getCause()));
        } else if (remaining.decrementAndGet() == 0) {
          result.complete(Try.success(Unit.unit()));
        }
      });
    }

    return result.onFailure(error -> futures.forEach(f -> f.cancel(true)));
  }

  static <T, U> IO<Either<Tuple2<T, Fiber<IO<?>, U>>, Tuple2<Fiber<IO<?>, T>, U>>> racePair(Fiber<IO<?>, T> f1, Fiber<IO<?>, U> f2) {
    var ft = toIO(f1).future.map(t -> Tuple.of(t, f2));
    var fu = toIO(f2).future.map(u -> Tuple.of(f1, u));
    var result = Future.either(ft, fu);
    return IO.async(r -> result.onComplete(r));
  }

  @Override
  public IO<T> join() {
    return IO.async(r -> future.onComplete(r));
  }

  @Override
  public IO<Unit> cancel() {
    return IO.exec(() -> future.cancel(true));
  }

  Try<T> resultNow() {
    return future.await();
  }
}
