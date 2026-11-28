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

  Monoid<L> monoid();

  default Tuple2<L, A> value() {
    return evaluate(this);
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

  default <V, R> Writer<V, R> bimap(
      Monoid<V> monoidV,
      Function1<? super L, ? extends V> mapper1,
      Function1<? super A, ? extends R> mapper2) {
    return new Bind<>(
        monoidV, this, result -> new Pure<>(monoidV, result.map(mapper1, mapper2)));
  }

  @Override
  default <B> Writer<L, B> flatMap(
      Function1<? super A, ? extends Kind<Writer<L, ?>, ? extends B>> mapper) {

    return new Bind<>(
        monoid(),
        this,
        result -> {
          Writer<L, B> next =
              mapper.andThen(WriterOf::<L, B>toWriter)
                  .apply(result.get2());

          return new Bind<>(
              monoid(),
              next,
              nextResult -> new Pure<>(
                  monoid(),
                  Tuple.of(
                      monoid().combine(
                          result.get1(),
                          nextResult.get1()
                      ),
                      nextResult.get2()
                  )
              )
          );
        }
    );
  }

  @Override
  default <R> Writer<L, R> andThen(Kind<Writer<L, ?>, ? extends R> next) {
    return flatMap(ignore -> next);
  }

  static <L, A> Writer<L, A> pure(Monoid<L> monoid, A value) {
    return writer(monoid, Tuple.of(monoid.zero(), value));
  }

  static <L, A> Writer<L, A> writer(Monoid<L> monoid, Tuple2<L, A> value) {
    return new Pure<>(monoid, value);
  }

  record Pure<L, A>(
      Monoid<L> monoid,
      Tuple2<L, A> result) implements Writer<L, A> {}

  record Bind<L, A, R, B>(
      Monoid<R> monoid,
      Writer<L, A> source,
      Function1<Tuple2<L, A>, Writer<R, B>> next) implements Writer<R, B> {}

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static <L, A> Tuple2<L, A> evaluate(Writer<L, A> writer) {

    Writer<?, ?> current = writer;

    Deque<Function1<Tuple2<Object, Object>, Writer<?, ?>>> stack = new ArrayDeque<>();

    while (true) {
      switch (current) {
        case Pure<?, ?> pure -> {
          Tuple2<Object, Object> result = (Tuple2<Object, Object>) pure.result();

          if (stack.isEmpty()) {
            return (Tuple2<L, A>) result;
          }

          current = stack.pop().apply(result);
        }
        case Bind<?, ?, ?, ?> bind -> {
          stack.push((Function1) bind.next());
          current = bind.source();
        }
      }
    }
  }
}
