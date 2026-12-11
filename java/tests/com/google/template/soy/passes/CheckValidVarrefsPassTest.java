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

package com.google.template.soy.passes;

import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.Iterables;
import com.google.template.soy.base.SourceFilePath;
import com.google.template.soy.base.internal.SoyFileSupplier;
import com.google.template.soy.error.ErrorReporter;
import com.google.template.soy.testing.SoyFileSetParserBuilder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link CheckValidVarrefsPass}. */
@RunWith(JUnit4.class)
public final class CheckValidVarrefsPassTest {

  private static final SoyFileSupplier NS1_FILE =
      SoyFileSupplier.Factory.create(
          "{namespace ns1}\n{export type Alias = string /}\n", SourceFilePath.forTest("ns1.soy"));
  private static final SoyFileSupplier NS2_FILE =
      SoyFileSupplier.Factory.create(
          "{namespace ns2}\n{export type Alias = int /}\n", SourceFilePath.forTest("ns2.soy"));
  private static final SoyFileSupplier EXTERNS_FILE =
      SoyFileSupplier.Factory.create(
          "{namespace externs}\n"
              + "import {Alias as A1} from 'ns1.soy';\n"
              + "import {Alias as A2} from 'ns2.soy';\n"
              + "{export extern fn: (x: A1) => bool}\n"
              + "  {autoimpl}{return true /}{/autoimpl}\n"
              + "{/extern}\n"
              + "{export extern fn: (x: A2) => bool}\n"
              + "  {autoimpl}{return false /}{/autoimpl}\n"
              + "{/extern}\n"
              + "{export extern single: (x: A1) => bool}\n"
              + "  {autoimpl}{return true /}{/autoimpl}\n"
              + "{/extern}\n",
          SourceFilePath.forTest("externs.soy"));

  @Test
  public void testImportedOverloadedExternWithSameNamedTypeShortName() {
    assertOverloadError(
        "{namespace caller}\n"
            + "import {fn} from 'externs.soy';\n"
            + "{template main}\n"
            + "  {let $ref: fn /}\n"
            + "  {$ref}\n"
            + "{/template}\n");
  }

  @Test
  public void testModuleImportOverloadedExternBind() {
    assertOverloadError(
        "{namespace caller}\n"
            + "import * as ext from 'externs.soy';\n"
            + "{template main}\n"
            + "  {let $bound: ext.fn.bind('a') /}\n"
            + "  {$bound}\n"
            + "{/template}\n");
  }

  @Test
  public void testNonOverloadedImportedExternAndDirectOverloadedCallAllowed() {
    SoyFileSetParserBuilder.forSuppliers(
            NS1_FILE,
            NS2_FILE,
            EXTERNS_FILE,
            SoyFileSupplier.Factory.create(
                "{namespace caller}\n"
                    + "import {fn, single} from 'externs.soy';\n"
                    + "{template main}\n"
                    + "  {let $ref: single /}\n"
                    + "  {$ref('a')}{fn('a')}{fn(1)}\n"
                    + "{/template}\n",
                SourceFilePath.forTest("caller.soy")))
        .errorReporter(ErrorReporter.exploding())
        .parse();
  }

  private static void assertOverloadError(String callerSoy) {
    ErrorReporter errorReporter = ErrorReporter.create();
    SoyFileSetParserBuilder.forSuppliers(
            NS1_FILE,
            NS2_FILE,
            EXTERNS_FILE,
            SoyFileSupplier.Factory.create(callerSoy, SourceFilePath.forTest("caller.soy")))
        .errorReporter(errorReporter)
        .parse();

    assertThat(errorReporter.getErrors()).hasSize(1);
    assertThat(Iterables.getOnlyElement(errorReporter.getErrors()).message())
        .isEqualTo("Cannot reference or bind overloaded functions.");
  }
}
