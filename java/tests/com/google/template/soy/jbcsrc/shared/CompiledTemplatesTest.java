/*
 * Copyright 2026 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.template.soy.jbcsrc.shared;

import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.template.soy.data.LoggingAdvisingAppendable;
import com.google.template.soy.data.LoggingAdvisingAppendable.BufferingAppendable;
import com.google.template.soy.data.SanitizedContent.ContentKind;
import com.google.template.soy.data.SoyValueProvider;
import com.google.template.soy.data.TemplateValue;
import com.google.template.soy.data.internal.ParamStore;
import com.google.template.soy.data.restricted.UndefinedData;
import com.google.template.soy.jbcsrc.shared.CompiledTemplates.TemplateData;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests for {@link CompiledTemplates.TemplateData} lazy initialization and thread safety. */
@RunWith(JUnit4.class)
public final class CompiledTemplatesTest {

  private static final int CONCURRENT_THREADS = 8;
  private static final int CONCURRENT_ITERATIONS = 20;

  private static final class StubCompiledTemplate extends CompiledTemplate {
    private final String output;

    StubCompiledTemplate() {
      this("");
    }

    StubCompiledTemplate(String output) {
      this.output = output;
    }

    @Override
    @Nullable
    public StackFrame render(
        @Nullable StackFrame frame,
        ParamStore params,
        LoggingAdvisingAppendable appendable,
        RenderContext context)
        throws IOException {
      if (!output.isEmpty()) {
        appendable.append(output);
      }
      return null;
    }
  }

  /** Fake compiled template class exposing public and private template factory/render methods. */
  public static final class FakeTemplates {
    static final AtomicInteger templateFactoryCalls = new AtomicInteger();

    @TemplateMetadata(
        contentKind = ContentKind.HTML,
        hasPositionalSignature = true,
        positionalParams = {"p"})
    public static CompiledTemplate publicTemplate() {
      templateFactoryCalls.incrementAndGet();
      return new StubCompiledTemplate();
    }

    @Nullable
    public static StackFrame publicTemplate(
        @Nullable StackFrame frame,
        ParamStore params,
        LoggingAdvisingAppendable appendable,
        RenderContext context) {
      return null;
    }

    @Nullable
    public static StackFrame publicTemplate(
        @Nullable StackFrame frame,
        SoyValueProvider p,
        LoggingAdvisingAppendable appendable,
        RenderContext context) {
      return null;
    }

    @SuppressWarnings("UnusedMethod") // Invoked reflectively by TemplateData
    @TemplateMetadata(contentKind = ContentKind.HTML)
    private static CompiledTemplate privateTemplate() {
      return new StubCompiledTemplate();
    }

    private FakeTemplates() {}
  }

  @Test
  public void templateData_cachesSingleInstanceAcrossColdAndWarmCalls() {
    FakeTemplates.templateFactoryCalls.set(0);
    TemplateData data = new TemplateData(FakeTemplates.class, "ns.publicTemplate");

    CompiledTemplate firstTemplate = data.template();
    CompiledTemplate secondTemplate = data.template();
    assertThat(secondTemplate).isSameInstanceAs(firstTemplate);
    assertThat(FakeTemplates.templateFactoryCalls.get()).isEqualTo(1);

    TemplateValue firstValue = data.templateValue();
    TemplateValue secondValue = data.templateValue();
    assertThat(secondValue).isSameInstanceAs(firstValue);
    assertThat(firstValue.compiledTemplate().orElseThrow()).isSameInstanceAs(firstTemplate);
    assertThat(FakeTemplates.templateFactoryCalls.get()).isEqualTo(1);

    MethodHandle firstRenderMethod = data.renderMethod();
    assertThat(data.renderMethod()).isSameInstanceAs(firstRenderMethod);

    MethodHandle firstPositionalMethod = data.positionalRenderMethod(1);
    assertThat(data.positionalRenderMethod(1)).isSameInstanceAs(firstPositionalMethod);
  }

  @Test
  public void templateData_concurrentTemplateLookupsReturnSameInstance() throws Exception {
    runConcurrentSingleInstanceCheck(
        data -> {
          FakeTemplates.templateFactoryCalls.set(0);
          return data::template;
        },
        (data, first) -> {
          assertThat(FakeTemplates.templateFactoryCalls.get()).isEqualTo(1);
          assertThat(data.template()).isSameInstanceAs(first);
        });
  }

  @Test
  public void templateData_concurrentTemplateValueLookupsReturnSameInstance() throws Exception {
    runConcurrentSingleInstanceCheck(
        data -> {
          FakeTemplates.templateFactoryCalls.set(0);
          return data::templateValue;
        },
        (data, first) -> {
          assertThat(FakeTemplates.templateFactoryCalls.get()).isEqualTo(1);
          assertThat(data.templateValue()).isSameInstanceAs(first);
          assertThat(first.compiledTemplate().orElseThrow()).isSameInstanceAs(data.template());
        });
  }

  @Test
  public void templateData_concurrentRenderMethodLookupsReturnSameInstance() throws Exception {
    runConcurrentSingleInstanceCheck(
        data -> data::renderMethod,
        (data, first) -> assertThat(data.renderMethod()).isSameInstanceAs(first));
  }

  @Test
  public void templateData_concurrentPositionalRenderMethodLookupsReturnSameInstance()
      throws Exception {
    runConcurrentSingleInstanceCheck(
        data -> () -> data.positionalRenderMethod(1),
        (data, first) -> assertThat(data.positionalRenderMethod(1)).isSameInstanceAs(first));
  }

  @Test
  public void templateData_privateTemplateThrowsOnRepeatedCalls() {
    TemplateData data = new TemplateData(FakeTemplates.class, "ns.privateTemplate");

    IllegalArgumentException firstError =
        assertThrows(IllegalArgumentException.class, data::template);
    assertThat(firstError).hasMessageThat().contains("private template: ns.privateTemplate");

    IllegalArgumentException secondError =
        assertThrows(IllegalArgumentException.class, data::template);
    assertThat(secondError).hasMessageThat().contains("private template: ns.privateTemplate");
  }

  @Test
  public void templateData_stubbingConstructorPublishesPreinitializedFields() throws Throwable {
    TemplateData original = new TemplateData(FakeTemplates.class, "ns.publicTemplate");
    CompiledTemplate stub = new StubCompiledTemplate("stub");
    TemplateData stubbed = new TemplateData(original, stub);

    assertThat(stubbed.template()).isSameInstanceAs(stub);

    BufferingAppendable renderOutput = LoggingAdvisingAppendable.buffering();
    StackFrame renderResult =
        (StackFrame)
            stubbed
                .renderMethod()
                .invoke(
                    (StackFrame) null,
                    ParamStore.EMPTY_INSTANCE,
                    renderOutput,
                    (RenderContext) null);
    assertThat(renderResult).isNull();
    assertThat(renderOutput.toString()).isEqualTo("stub");

    BufferingAppendable positionalOutput = LoggingAdvisingAppendable.buffering();
    StackFrame positionalResult =
        (StackFrame)
            stubbed
                .positionalRenderMethod(1)
                .invoke(
                    (StackFrame) null,
                    UndefinedData.INSTANCE,
                    positionalOutput,
                    (RenderContext) null);
    assertThat(positionalResult).isNull();
    assertThat(positionalOutput.toString()).isEqualTo("stub");

    TemplateValue value = stubbed.templateValue();
    assertThat(stubbed.templateValue()).isSameInstanceAs(value);
    assertThat(value.compiledTemplate().orElseThrow()).isSameInstanceAs(stub);
  }

  @Test
  public void templateData_warmLookupsDoNotAcquireMonitor() throws Exception {
    TemplateData data = new TemplateData(FakeTemplates.class, "ns.publicTemplate");
    CompiledTemplate expectedTemplate = data.template();
    TemplateValue expectedValue = data.templateValue();
    MethodHandle expectedRenderMethod = data.renderMethod();
    MethodHandle expectedPositionalMethod = data.positionalRenderMethod(1);

    ImmutableList<Object> warmResults =
        runWhileMonitorHeld(
            data,
            () ->
                ImmutableList.of(
                    data.template(),
                    data.templateValue(),
                    data.renderMethod(),
                    data.positionalRenderMethod(1)));

    assertThat(warmResults.get(0)).isSameInstanceAs(expectedTemplate);
    assertThat(warmResults.get(1)).isSameInstanceAs(expectedValue);
    assertThat(warmResults.get(2)).isSameInstanceAs(expectedRenderMethod);
    assertThat(warmResults.get(3)).isSameInstanceAs(expectedPositionalMethod);
  }

  @Test
  public void templateData_stubbedPreinitializedLookupsDoNotAcquireMonitor() throws Exception {
    TemplateData original = new TemplateData(FakeTemplates.class, "ns.publicTemplate");
    CompiledTemplate stub = new StubCompiledTemplate("stub");
    TemplateData stubbed = new TemplateData(original, stub);

    ImmutableList<Object> results =
        runWhileMonitorHeld(
            stubbed,
            () ->
                ImmutableList.of(
                    stubbed.template(), stubbed.renderMethod(), stubbed.positionalRenderMethod(1)));

    assertThat(results.get(0)).isSameInstanceAs(stub);
    assertThat(results.get(1)).isSameInstanceAs(stubbed.renderMethod());
    assertThat(results.get(2)).isSameInstanceAs(stubbed.positionalRenderMethod(1));
  }

  private static <T> T runWhileMonitorHeld(Object monitor, Callable<T> task) throws Exception {
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      synchronized (monitor) {
        return pool.submit(task).get(5, SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private static <T> void runConcurrentSingleInstanceCheck(
      Function<TemplateData, Supplier<T>> supplierFactory, BiConsumer<TemplateData, T> verifier)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_THREADS);
    try {
      for (int i = 0; i < CONCURRENT_ITERATIONS; i++) {
        TemplateData data = new TemplateData(FakeTemplates.class, "ns.publicTemplate");
        Supplier<T> supplier = supplierFactory.apply(data);
        CyclicBarrier barrier = new CyclicBarrier(CONCURRENT_THREADS);
        List<Callable<T>> tasks = new ArrayList<>(CONCURRENT_THREADS);
        for (int t = 0; t < CONCURRENT_THREADS; t++) {
          tasks.add(() -> {
            barrier.await();
            return supplier.get();
          });
        }
        List<Future<T>> futures = pool.invokeAll(tasks);
        T first = futures.get(0).get();
        assertThat(first).isNotNull();
        for (Future<T> future : futures) {
          assertThat(future.get()).isSameInstanceAs(first);
        }
        verifier.accept(data, first);
      }
    } finally {
      pool.shutdownNow();
    }
  }
}
