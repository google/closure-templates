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

package com.google.template.soy;

import com.google.common.collect.ImmutableList;
import com.google.template.soy.SoyFileSet.JsAndIdomResult;
import com.google.template.soy.idomsrc.SoyIdomSrcOptions;
import com.google.template.soy.jssrc.SoyJsSrcOptions;
import org.kohsuke.args4j.Option;

/**
 * Executable for compiling a set of Soy files into both JS source files ({@code *.soy.js}) and
 * Incremental DOM source files ({@code *.idom.soy.js}) in a single invocation, sharing parsing and
 * backend-independent compiler passes.
 */
public final class SoyToJsAndIdomSrcCompiler extends AbstractSoyCompiler {

  @Option(name = "--dependOnCssHeader", usage = "Adds requirecss for the generated CSS header.")
  private boolean dependOnCssHeader = false;

  @Option(name = "--shouldGenerateGoogMsgDefs", usage = "Generates goog.getMsg definitions.")
  private boolean shouldGenerateGoogMsgDefs = false;

  @Option(name = "--googMsgsAreExternal", usage = "Generates MSG_EXTERNAL_<soyGeneratedMsgId>.")
  private boolean googMsgsAreExternal = false;

  @Option(name = "--useGoogIsRtlForBidiGlobalDir", usage = "Uses goog.i18n.bidi.IS_RTL.")
  private boolean useGoogIsRtlForBidiGlobalDir = false;

  private final PerInputOutputFiles outputFiles =
      new PerInputOutputFiles("soy.js", PerInputOutputFiles.JS_JOINER);

  SoyToJsAndIdomSrcCompiler(PluginLoader loader, SoyInputCache cache) {
    super(loader, cache);
  }

  SoyToJsAndIdomSrcCompiler() {}

  public static void main(String[] args) {
    new SoyToJsAndIdomSrcCompiler().runMain(args);
  }

  @Override
  protected void validateFlags() {
    outputFiles.validateFlags();
    if (outputFiles.getOutputDirectoryFlag().isEmpty()) {
      exitWithError("Must set --outputDirectory for combined JSSRC and IDOM compilation.");
    }
    if (!shouldGenerateGoogMsgDefs) {
      exitWithError("--shouldGenerateGoogMsgDefs must be set");
    }
    if (!useGoogIsRtlForBidiGlobalDir) {
      exitWithError("--useGoogIsRtlForBidiGlobalDir must be set");
    }
  }

  @Override
  Iterable<?> extraFlagsObjects() {
    return ImmutableList.of(outputFiles);
  }

  @Override
  protected void compile(SoyFileSet.Builder sfsBuilder) {
    SoyFileSet sfs = sfsBuilder.build();
    SoyJsSrcOptions jsSrcOptions =
        SoyJsSrcOptions.builder()
            .setDependOnCssHeader(dependOnCssHeader)
            .setShouldGenerateGoogMsgDefs(shouldGenerateGoogMsgDefs)
            .setGoogMsgsAreExternal(googMsgsAreExternal)
            .setUseGoogIsRtlForBidiGlobalDir(useGoogIsRtlForBidiGlobalDir)
            .setKytheMode(kytheMode)
            .setSourceMapMode(sourceMapMode)
            .build();
    SoyIdomSrcOptions idomSrcOptions =
        SoyIdomSrcOptions.builder()
            .setDependOnCssHeader(dependOnCssHeader)
            .setGoogMsgsAreExternal(googMsgsAreExternal)
            .setKytheMode(kytheMode)
            .setSourceMapMode(sourceMapMode)
            .build();

    JsAndIdomResult result = sfs.compileToJsAndIdomSrcInternal(jsSrcOptions, idomSrcOptions);
    outputFiles.writeFiles(srcs, result.jsOutputs());
    outputFiles.writeFilesWithExtension(srcs, result.idomOutputs(), "idom.soy.js");
  }
}
