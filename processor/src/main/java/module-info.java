import com.github.tonivade.purefun.processor.HigherKindProcessor;

module com.github.tonivade.purefun.processor {
  exports com.github.tonivade.purefun.processor;

  provides javax.annotation.processing.Processor with HigherKindProcessor;

  requires transitive java.compiler;
  requires transitive com.github.tonivade.purefun.annotation;
  requires static org.jspecify;
}