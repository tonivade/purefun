module com.github.tonivade.purefun.free {
  exports com.github.tonivade.purefun.free;

  requires java.compiler;

  requires transitive com.github.tonivade.purefun.annotation;
  requires transitive com.github.tonivade.purefun.core;
  requires transitive com.github.tonivade.purefun.typeclasses;
}