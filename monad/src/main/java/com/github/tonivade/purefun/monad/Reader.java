/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.monad;

import static com.github.tonivade.purefun.core.Function1.identity;

import com.github.tonivade.purefun.HigherKind;
import com.github.tonivade.purefun.Kind;
import com.github.tonivade.purefun.core.Bindable;
import com.github.tonivade.purefun.core.Function1;

import java.util.ArrayDeque;
import java.util.Deque;

@HigherKind
public sealed interface Reader<R, A> extends ReaderOf<R, A>, Bindable<Reader<R, ?>, A> {

  record Pure<R, A>(A value) implements Reader<R, A> {}
  record Access<R, A>(
      Function1<? super R, ? extends Kind<Reader<R, ?>, ? extends A>> mapper) implements Reader<R, A> {}
  record FlatMap<R, A, B>(
      Kind<Reader<R, ?>, A> current,
      Function1<? super A, ? extends Kind<Reader<R, ?>, ? extends B>> mapper) implements Reader<R, B> {}

  @SuppressWarnings("unchecked")
  default A eval(R reader) {
    Reader<R, ?> current = this;
    Deque<Function1<Object, Kind<Reader<R, ?>, ?>>> stack = new ArrayDeque<>();

    while (true) {
      switch (current) {

        case Pure(var value) -> {
          if (stack.isEmpty()) {
            return (A) value;
          }
          current = ReaderOf.toReader(stack.pop().apply(value));
        }

        case FlatMap(var next, var mapper) -> {
          stack.push((Function1<Object, Kind<Reader<R, ?>, ?>>) mapper);
          current = ReaderOf.toReader(next);
        }

        case Access(var mapper) -> {
          current = ReaderOf.toReader(mapper.apply(reader));
        }
      }
    }
  }

  @Override
  default <B> Reader<R, B> map(Function1<? super A, ? extends B> mapper) {
    return flatMap(mapper.andThen(Reader::pure));
  }

  @Override
  default <B> Reader<R, B> flatMap(Function1<? super A, ? extends Kind<Reader<R, ?>, ? extends B>> mapper) {
    return new FlatMap<>(this, mapper);
  }

  default <B> Reader<R, B> andThen(Reader<R, ? extends B> next) {
    return flatMap(ignore -> next);
  }

  static <R> Reader<R, R> env() {
    return reader(identity());
  }

  static <R, A> Reader<R, A> pure(A value) {
    return new Pure<>(value);
  }

  static <R, A> Reader<R, A> reader(Function1<? super R, ? extends A> run) {
    return new Access<>(reader -> pure(run.apply(reader)));
  }
}
