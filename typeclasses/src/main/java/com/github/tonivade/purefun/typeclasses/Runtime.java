/*
 * Copyright (c) 2018-2026, Antonio Gabriel Muñoz Conejo <me at tonivade dot es>
 * Distributed under the terms of the MIT License
 */
package com.github.tonivade.purefun.typeclasses;

import com.github.tonivade.purefun.Kind;

import com.github.tonivade.purefun.data.Sequence;

public interface Runtime<F extends Kind<F, ?>> {

  <T> T run(Kind<F, T> value);

  <T> Sequence<T> run(Sequence<Kind<F, T>> values);
}