/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.monad;

import static com.github.tonivade.purefun.data.Sequence.listOf;
import static com.github.tonivade.purefun.monad.Reader.pure;
import static com.github.tonivade.purefun.monad.Reader.reader;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.github.tonivade.purefun.data.ImmutableList;

public class ReaderTest {

  @Test
  public void flatMap() {
    Reader<ImmutableList<String>, String> reader = begin("<")
        .flatMap(this::read1)
        .flatMap(this::read2)
        .flatMap(this::read3)
        .flatMap(str -> end(str, ">"))
        .map(String::toUpperCase);

    assertEquals("<ABC>", reader.eval(listOf("a", "b", "c")));
  }

  @Test
  void shouldBeStackSafe() {
    Reader<Integer, Integer> reader = Reader.pure(0);

    for (int i = 0; i < 100_000; i++) {
      reader = reader.flatMap(value -> Reader.pure(value + 1));
    }

    assertEquals(100_000, reader.eval(0));
  }

  @Test
  void shouldBeStackSafeWithEnvironmentAccess() {
    Reader<Integer, Integer> reader = Reader.pure(0);

    for (int i = 0; i < 100_000; i++) {
      reader = reader.flatMap(value ->
          Reader.<Integer, Integer>reader(env -> value + env)
      );
    }

    assertEquals(100_000_000, reader.eval(1_000));
  }

  private Reader<ImmutableList<String>, String> begin(String str) {
    return pure(str);
  }

  private Reader<ImmutableList<String>, String> read1(String str) {
    return reader(list -> str + list.head().getOrElse(""));
  }

  private Reader<ImmutableList<String>, String> read2(String str) {
    return reader(list -> str + list.tail().head().getOrElse(""));
  }

  private Reader<ImmutableList<String>, String> read3(String str) {
    return reader(list -> str + list.tail().tail().head().getOrElse(""));
  }

  private Reader<ImmutableList<String>, String> end(String str, String end) {
    return reader(list -> str + end);
  }
}
