/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.monad;

import static com.github.tonivade.purefun.core.Function1.cons;
import static com.github.tonivade.purefun.core.Function1.identity;

import com.github.tonivade.purefun.HigherKind;
import com.github.tonivade.purefun.Kind;
import com.github.tonivade.purefun.core.Bindable;
import com.github.tonivade.purefun.core.Function1;
import com.github.tonivade.purefun.core.Tuple;
import com.github.tonivade.purefun.core.Tuple2;
import com.github.tonivade.purefun.typeclasses.Monoid;

import java.util.ArrayDeque;
import java.util.Deque;

@HigherKind
public sealed interface Writer<L, A> extends WriterOf<L, A>, Bindable<Writer<L, ?>, A> {

  record Pure<L, A>(
      Monoid<L> monoid, Tuple2<L, A> value) implements Writer<L, A> {}
  record Access<L, A>(
      Monoid<L> monoid,
      Function1<? super L, ? extends Kind<Writer<L, ?>, A>> mapper) implements Writer<L, A> {}
  record FlatMap<L, A, B>(
      Monoid<L> monoid,
      Kind<Writer<L, ?>, A> current,
      Function1<? super A, ? extends Kind<Writer<L, ?>, ? extends B>> mapper) implements Writer<L, B> {}

  Monoid<L> monoid();

  @SuppressWarnings("unchecked")
  default Tuple2<L, A> value() {
    Writer<L, ?> current = this;
    Deque<Function1<Object, Kind<Writer<L, ?>, ?>>> stack = new ArrayDeque<>();
    L log = monoid().zero();

    while (true) {
      switch (current) {

        case Pure(var ignore, var value) -> {
          log = monoid().combine(log, value.get1());

          if (stack.isEmpty()) {
            return (Tuple2<L, A>) Tuple.of(log, value.get2());
          }

          current = WriterOf.toWriter(
              stack.pop().apply(value.get2()));
        }

        case FlatMap(var ignore, var next, var mapper) -> {
          stack.push((Function1<Object, Kind<Writer<L, ?>, ?>>) mapper);
          current = WriterOf.toWriter(next);
        }

        case Access(var ignore, var run) -> {
          current = WriterOf.toWriter(run.apply(log));
        }
      }
    }
  }

  default A getValue() {
    return value().get2();
  }

  default L getLog() {
    return value().get1();
  }

  @Override
  default <B> Writer<L, B> map(Function1<? super A, ? extends B> mapper) {
    return bimap(monoid(), identity(), mapper);
  }

  default <R> Writer<R, A> mapLog(Monoid<R> monoidR, Function1<? super L, ? extends R> mapper) {
    return bimap(monoidR, mapper, identity());
  }

  default Writer<L, A> append(L log2) {
    return mapLog(monoid(), log1 -> monoid().combine(log1, log2));
  }

  default Writer<L, A> reset() {
    return mapLog(monoid(), cons(monoid().zero()));
  }

  default <V, R> Writer<V, R> bimap(Monoid<V> monoidV,
                                    Function1<? super L, ? extends V> mapper1,
                                    Function1<? super A, ? extends R> mapper2) {
    return writer(monoidV, value().map(mapper1, mapper2));
  }

  @Override
  default <B> Writer<L, B> flatMap(Function1<? super A, ? extends Kind<Writer<L, ?>, ? extends B>> mapper) {
    return new FlatMap<>(monoid(), this, mapper);
  }

  @Override
  default <R> Writer<L, R> andThen(Kind<Writer<L, ?>, ? extends R> next) {
    return flatMap(ignore -> next);
  }

  static <L, A> Writer<L, A> pure(Monoid<L> monoid, A value) {
    return new Pure<>(monoid, Tuple.of(monoid.zero(), value));
  }

  static <L, A> Writer<L, A> writer(Monoid<L> monoid, Tuple2<L, A> value) {
    return new Access<>(monoid, ignore -> new Pure<>(monoid, value));
  }
}
