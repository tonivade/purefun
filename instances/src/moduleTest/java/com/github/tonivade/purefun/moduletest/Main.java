/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.moduletest;

import com.github.tonivade.purefun.Kind;
import com.github.tonivade.purefun.core.Unit;
import com.github.tonivade.purefun.free.Free;
import com.github.tonivade.purefun.instances.IOInstances;
import com.github.tonivade.purefun.instances.OptionInstances;
import com.github.tonivade.purefun.monad.IO;
import com.github.tonivade.purefun.monad.IOOf;
import com.github.tonivade.purefun.transformer.OptionT;
import com.github.tonivade.purefun.type.Option;
import com.github.tonivade.purefun.typeclasses.Instances;
import com.github.tonivade.purefun.typeclasses.Monad;

public final class Main {

  private Main() {}

  public static void main(String[] args) {
    check(Main.class.getModule().isNamed(), "application should run on the module path");

    Monad<Option<?>> monad = OptionInstances.monad();
    check(monad.pure(1).equals(Option.some(1)), "OptionInstances.monad()");

    Monad<Option<?>> reflective = Instances.<Option<?>>monad();
    check(reflective.pure(1).equals(Option.some(1)), "Instances.monad()");

    IO<Unit> println = IOInstances.console().println("hello from a named module").fix(IOOf::toIO);
    println.unsafeRunSync();

    check(OptionT.some(monad, 1).value().equals(Option.some(Option.some(1))), "OptionT");
    check(Free.<Option<?>, Integer>pure(1) != null, "Free");

    Kind<Box<?>, String> box = new Box<>("value");
    check(box.<Box<String>>fix(BoxOf::toBox).value().equals("value"), "@HigherKind");
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }
}
