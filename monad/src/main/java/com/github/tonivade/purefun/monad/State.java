/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.monad;

import static com.github.tonivade.purefun.core.Unit.unit;
import static com.github.tonivade.purefun.data.ImmutableList.empty;

import com.github.tonivade.purefun.HigherKind;
import com.github.tonivade.purefun.Kind;
import com.github.tonivade.purefun.core.Bindable;
import com.github.tonivade.purefun.core.Function1;
import com.github.tonivade.purefun.core.Function2;
import com.github.tonivade.purefun.core.Operator1;
import com.github.tonivade.purefun.core.Tuple;
import com.github.tonivade.purefun.core.Tuple2;
import com.github.tonivade.purefun.core.Unit;
import com.github.tonivade.purefun.data.Sequence;

import java.util.ArrayDeque;
import java.util.Deque;

@HigherKind
public sealed interface State<S, A> extends StateOf<S, A>, Bindable<State<S, ?>, A> {

  record Pure<S, A>(Tuple2<S, A> value) implements State<S, A> {}
  record Access<S, A>(
      Function1<? super S, ? extends Kind<State<S, ?>, ? extends A>> mapper) implements State<S, A> {}
  record FlatMap<S, A, R>(
      Kind<State<S, ?>, A> current,
      Function1<? super A, ? extends Kind<State<S, ?>, ? extends R>> next) implements State<S, R> {}

  @SuppressWarnings("unchecked")
  default Tuple2<S, A> run(S state) {
    S currentState = state;
    State<S, ?> current = this;
    Deque<Function1<Object, Kind<State<S, ?>, ?>>> stack = new ArrayDeque<>();

    while (true) {
      switch (current) {
        case Pure(var value) -> {
          if (stack.isEmpty()) {
            return (Tuple2<S, A>) value;
          }
          currentState = value.get1();
          current = StateOf.toState(stack.pop().apply(value.get2()));
        }
        case FlatMap(var next, var mapper) -> {
          stack.push((Function1<Object, Kind<State<S, ?>, ?>>) mapper);
          current = StateOf.toState(next);
        }
        case Access(var mapper) -> {
          current = StateOf.toState(mapper.apply(currentState));
        }
      }
    }
  }

  @Override
  default <R> State<S, R> map(Function1<? super A, ? extends R> mapper) {
    return flatMap(mapper.andThen(State::pure));
  }

  @Override
  default <R> State<S, R> flatMap(Function1<? super A, ? extends Kind<State<S, ?>, ? extends R>> mapper) {
    return new FlatMap<>(this, mapper);
  }

  @Override
  default <R> State<S, R> andThen(Kind<State<S, ?>, ? extends R> next) {
    return flatMap(ignore -> next);
  }

  default A eval(S state) {
    return run(state).get2();
  }

  default S runS(S state) {
    return run(state).get1();
  }

  static <S, A> State<S, A> state(Function1<S, Tuple2<S, A>> runState) {
    return new Access<>(state -> new Pure<>(runState.apply(state)));
  }

  static <S, A> State<S, A> pure(A value) {
    return new Access<>(state -> new Pure<>(Tuple.of(state, value)));
  }

  static <S> State<S, S> get() {
    return new Access<>(state -> pure(state));
  }

  static <S> State<S, Unit> set(S value) {
    return new Access<>(state -> new Pure<>(Tuple2.of(value, unit())));
  }

  static <S> State<S, Unit> modify(Operator1<S> mapper) {
    return new Access<>(state -> new Pure<>(Tuple2.of(mapper.apply(state), unit())));
  }

  static <S, A> State<S, A> inspect(Function1<? super S, ? extends A> mapper) {
    return new Access<>(state -> new Pure<>(Tuple2.of(state, mapper.apply(state))));
  }

  static <S, A> State<S, Sequence<A>> traverse(Sequence<State<S, A>> states) {
    return states.foldLeft(pure(empty()),
        (State<S, Sequence<A>>sa, State<S, A> sb) -> map2(sa, sb, Sequence::append));
  }

  static <S, A, B, C> State<S, C> map2(State<S, ? extends A> sa, State<S, ? extends B> sb,
                                       Function2<? super A, ? super B, ? extends C> mapper) {
    return sa.flatMap(a -> sb.map(b -> mapper.curried().apply(a).apply(b)));
  }
}
