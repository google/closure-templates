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

package com.google.template.soy.jbcsrc.internal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.base.VerifyException;
import com.google.template.soy.jbcsrc.restricted.TypeInfo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Tests for {@link SoyClassWriter}. */
@RunWith(JUnit4.class)
public final class SoyClassWriterTest {

  private static final TypeInfo TEST_CLASS =
      TypeInfo.create("com.google.template.soy.jbcsrc.gen.SoyClassWriterTestClass", false);

  @Test
  public void visitMethod_duplicateNameAndDescriptor_throwsVerifyException() {
    SoyClassWriter writer = SoyClassWriter.builder(TEST_CLASS).build();
    emitBooleanStub(writer, "isPendingReview", "(Ljava/lang/Object;)Z");

    VerifyException thrown =
        assertThrows(
            VerifyException.class,
            () -> emitBooleanStub(writer, "isPendingReview", "(Ljava/lang/Object;)Z"));

    assertThat(thrown)
        .hasMessageThat()
        .contains("Duplicate method isPendingReview(Ljava/lang/Object;)Z");
    assertThat(thrown).hasMessageThat().contains(TEST_CLASS.className());
  }

  @Test
  public void visitMethod_distinctNameOrDescriptor_succeeds() {
    SoyClassWriter writer = SoyClassWriter.builder(TEST_CLASS).build();
    emitBooleanStub(writer, "overloaded", "(Ljava/lang/String;)Z");
    emitBooleanStub(writer, "overloaded", "(J)Z");
    emitBooleanStub(writer, "other", "(J)Z");
    emitVoidStub(writer, "overloaded", "(J)V");
    writer.visitEnd();

    ClassData classData = writer.toClassData();
    assertThat(classData.type()).isEqualTo(TEST_CLASS);
    assertThat(classData.data()).isNotEmpty();
  }

  private static void emitBooleanStub(SoyClassWriter writer, String name, String descriptor) {
    MethodVisitor mv =
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, descriptor, null, null);
    mv.visitCode();
    mv.visitInsn(Opcodes.ICONST_0);
    mv.visitInsn(Opcodes.IRETURN);
    mv.visitMaxs(0, 0);
    mv.visitEnd();
  }

  private static void emitVoidStub(SoyClassWriter writer, String name, String descriptor) {
    MethodVisitor mv =
        writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, descriptor, null, null);
    mv.visitCode();
    mv.visitInsn(Opcodes.RETURN);
    mv.visitMaxs(0, 0);
    mv.visitEnd();
  }
}
