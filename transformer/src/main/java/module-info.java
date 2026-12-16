module com.github.tonivade.purefun.transformer {
  exports com.github.tonivade.purefun.transformer;

  requires java.compiler;

  requires transitive com.github.tonivade.purefun.annotation;
  requires transitive com.github.tonivade.purefun.core;
  requires transitive com.github.tonivade.purefun.typeclasses;
  requires transitive static org.jspecify;
}