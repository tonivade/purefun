/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.monad;

import static com.github.tonivade.purefun.data.Sequence.listOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.github.tonivade.purefun.core.Tuple;
import com.github.tonivade.purefun.data.ImmutableList;
import com.github.tonivade.purefun.data.Sequence;
import com.github.tonivade.purefun.instances.SequenceInstances;
import com.github.tonivade.purefun.typeclasses.Monoid;

import org.junit.jupiter.api.Test;

public class WriterTest {

  @Test
  public void writerTest() {
    Writer<Sequence<String>, Integer> writer = WriterTest.<String, Integer>listPure(5)
        .flatMap(value -> listWriter("add 5", value + 5))
        .flatMap(value -> listWriter("plus 2", value * 2));

    assertAll(() -> assertEquals(Integer.valueOf(20), writer.getValue()),
              () -> assertEquals(listOf("add 5", "plus 2"), writer.getLog()));
  }

  @Test
  void shouldMapLog() {
    Monoid<String> stringMonoid = Monoid.string();

    Monoid<ImmutableList<String>> listMonoid = Monoid.of(ImmutableList.empty(), ImmutableList::appendAll);

    Writer<String, Integer> writer = Writer.writer(stringMonoid, Tuple.of("hello", 10));

    Writer<ImmutableList<String>, Integer> result =
        writer.mapLog(listMonoid, ImmutableList::of).append(ImmutableList.of("other"));

    assertAll(
        () -> assertEquals(ImmutableList.of("hello", "other"), result.getLog()),
        () -> assertEquals(10, result.getValue()),
        () -> assertSame(listMonoid, result.monoid()));
  }

  @Test
  void shouldBimap() {
    Monoid<String> stringMonoid = Monoid.string();

    Monoid<ImmutableList<String>> listMonoid = Monoid.of(ImmutableList.empty(), ImmutableList::appendAll);

    Writer<String, Integer> writer = Writer.writer(stringMonoid, Tuple.of("hello", 10));

    Writer<ImmutableList<String>, String> result =
        writer.bimap(listMonoid, ImmutableList::of, Object::toString).append(ImmutableList.of("other"));

    assertAll(
        () -> assertEquals(ImmutableList.of("hello", "other"), result.getLog()),
        () -> assertEquals("10", result.getValue()),
        () -> assertSame(listMonoid, result.monoid()));
  }

  @Test
  void shouldMapLogAfterFlatMap() {
    Monoid<String> stringMonoid = Monoid.string();

    Monoid<ImmutableList<String>> listMonoid = Monoid.of(ImmutableList.empty(), ImmutableList::appendAll);

    Writer<String, Integer> writer =
        Writer.writer(stringMonoid, Tuple.of("first", 10))
            .flatMap(value ->
                Writer.writer(
                    stringMonoid,
                    Tuple.of("second", value + 1)
                )
            );

    Writer<ImmutableList<String>, Integer> result = writer.mapLog(listMonoid, log -> ImmutableList.of(log));

    assertAll(
        () -> assertEquals(
            ImmutableList.of("firstsecond"),
            result.getLog()
        ),
        () -> assertEquals(11, result.getValue())
    );
  }

  @Test
  void shouldFlatMapAfterMapLog() {
    Monoid<String> stringMonoid = Monoid.string();

    Monoid<ImmutableList<String>> listMonoid = Monoid.of(ImmutableList.empty(), ImmutableList::appendAll);

    Writer<ImmutableList<String>, Integer> writer =
        Writer.writer(stringMonoid, Tuple.of("first", 10))
            .mapLog(listMonoid, ImmutableList::of)
            .flatMap(value ->
                Writer.writer(
                    listMonoid,
                    Tuple.of(ImmutableList.of("second"), value + 1)
                )
            );

    assertAll(
        () -> assertEquals(
            ImmutableList.of("first", "second"),
            writer.getLog()
        ),
        () -> assertEquals(11, writer.getValue())
    );
  }

  @Test
  void shouldBimapAfterFlatMap() {
    Monoid<String> stringMonoid = Monoid.string();

    Monoid<ImmutableList<String>> listMonoid = Monoid.of(ImmutableList.empty(), ImmutableList::appendAll);

    Writer<String, Integer> writer =
        Writer.writer(stringMonoid, Tuple.of("first", 10))
            .flatMap(value ->
                Writer.writer(
                    stringMonoid,
                    Tuple.of("second", value + 1)
                )
            );

    Writer<ImmutableList<String>, String> result =
        writer.bimap(
            listMonoid,
            log -> ImmutableList.of(log.toUpperCase()),
            Object::toString
        );

    assertAll(
        () -> assertEquals(
            ImmutableList.of("FIRSTSECOND"),
            result.getLog()
        ),
        () -> assertEquals("11", result.getValue())
    );
  }

  @Test
  void shouldMapLogMultipleTimes() {
    Monoid<String> stringMonoid = Monoid.string();
    Monoid<ImmutableList<String>> listMonoid =
        Monoid.of(ImmutableList.empty(), ImmutableList::appendAll);

    Writer<String, Integer> writer =
        Writer.writer(stringMonoid, Tuple.of("hello", 10));

    Writer<ImmutableList<String>, Integer> first =
        writer.mapLog(listMonoid, ImmutableList::of);

    Writer<String, Integer> second =
        first.mapLog(stringMonoid, list -> String.join(",", list));

    assertEquals("hello", second.getLog());
    assertEquals(10, second.getValue());
  }

  @Test
  void shouldBeStackSafe() {
    Writer<String, Integer> writer = Writer.pure(Monoid.string(), 0);

    for (int i = 0; i < 100_000; i++) {
      writer = writer.flatMap(
          value -> Writer.writer(
              Monoid.string(),
              Tuple.of("x", value + 1)
          )
      );
    }

    var result = writer.value();

    assertEquals(100_000, result.get2());
    assertEquals(100_000, result.get1().length());
  }

  private static <T, A> Writer<Sequence<T>, A> listPure(A value) {
    return Writer.pure(SequenceInstances.monoid(), value);
  }

  private static <T, A> Writer<Sequence<T>, A> listWriter(T log, A value) {
    return Writer.writer(SequenceInstances.monoid(), Tuple.of(listOf(log), value));
  }
}