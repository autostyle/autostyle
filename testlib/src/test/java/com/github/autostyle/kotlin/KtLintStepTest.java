/*
 * Copyright 2016 DiffPlug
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
package com.github.autostyle.kotlin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.autostyle.FormatterStep;
import com.github.autostyle.ResourceHarness;
import com.github.autostyle.SerializableEqualityTester;
import com.github.autostyle.StepHarness;
import com.github.autostyle.TestProvisioner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.nio.file.Files;
import java.util.Map;

public class KtLintStepTest extends ResourceHarness {
  @Test
  public void behavior() throws Throwable {
    // Must use jcenter because `com.andreapivetta.kolor:kolor:0.0.2` isn't available on mavenCentral.
    // It is a dependency of ktlint.
    FormatterStep step = KtLintStep.create(TestProvisioner.mavenCentral());
    StepHarness.forStep(step)
        .testResource("kotlin/ktlint/basic.dirty", "kotlin/ktlint/basic.clean")
        .testException("kotlin/ktlint/unsolvable.dirty", assertion -> {
          assertion.isInstanceOf(AssertionError.class);
          assertion.hasMessage("Error on line: 1, column: 1\n" +
              "Wildcard import");
        });
  }

  @Test
  public void worksShyiko() throws Throwable {
    // Must use jcenter because `com.andreapivetta.kolor:kolor:0.0.2` isn't available on mavenCentral.
    // It is a dependency of ktlint.
    FormatterStep step = KtLintStep.create("0.31.0", TestProvisioner.mavenCentral());
    StepHarness.forStep(step)
        .testResource("kotlin/ktlint/basic.dirty", "kotlin/ktlint/basic.clean")
        .testException("kotlin/ktlint/unsolvable.dirty", assertion -> {
          assertion.isInstanceOf(AssertionError.class);
          assertion.hasMessage("Error on line: 1, column: 1\n" +
              "Wildcard import");
        });
  }

  // Regression test to ensure it works on the version it switched to Pinterest (version 0.32.0)
  // but before 0.34.
  // https://github.com/diffplug/spotless/issues/419
  @Test
  public void worksPinterestAndPre034() throws Throwable {
    // Must use jcenter because `com.andreapivetta.kolor:kolor:0.0.2` isn't available on mavenCentral.
    // It is a dependency of ktlint.
    FormatterStep step = KtLintStep.create("0.32.0", TestProvisioner.mavenCentral());
    StepHarness.forStep(step)
        .testResource("kotlin/ktlint/basic.dirty", "kotlin/ktlint/basic.clean")
        .testException("kotlin/ktlint/unsolvable.dirty", assertion -> {
          assertion.isInstanceOf(AssertionError.class);
          assertion.hasMessage("Error on line: 1, column: 1\n" +
              "Wildcard import");
        });
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.46.0", "0.46.1", "0.47.0", "0.47.1", "2.0.0"})
  public void formatsKotlinWithDisabledRule(String version) throws Throwable {
    FormatterStep step = KtLintStep.create(version, TestProvisioner.mavenCentral(),
        Map.of("disabled_rules", "no-wildcard-imports"));
    StepHarness.forStep(step).test(
        "import java.time.*\n\nval today=LocalDate.now()\n",
        "import java.time.*\n\nval today = LocalDate.now()\n");
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.46.1", "0.47.1", "2.0.0"})
  public void formatsScriptStatements(String version) throws Throwable {
    FormatterStep step = KtLintStep.createForScript(version, TestProvisioner.mavenCentral());
    StepHarness.forStep(step).test("println(1+2)\n", "println(1 + 2)\n");
  }

  @Test
  public void ruleEngineReportsRemainingViolations() {
    FormatterStep step = KtLintStep.create("2.0.0", TestProvisioner.mavenCentral());
    assertThatThrownBy(() -> step.format("import java.time.*\n\nval today=LocalDate.now()\n", new File("")))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("Wildcard import");
  }

  @Test
  public void ruleEngineUsesSourcePathAndFormatsInMemoryText() throws Throwable {
    FormatterStep step = KtLintStep.createForScript("2.0.0", TestProvisioner.mavenCentral());
    setFile(".editorconfig").toContent("root = true\n[*.kts]\nindent_size = 2\nend_of_line = crlf\n");
    setFile("sample.gradle.kts").toContent("println(\"on disk\")\n");
    var source = rootFolder().toPath().resolve("sample.gradle.kts");

    assertThat(step.format("if (true) {\n    println(1+2)\n}\n", source.toFile()))
        .isEqualTo("if (true) {\n  println(1 + 2)\n}\n");
    assertThat(Files.readString(source)).isEqualTo("println(\"on disk\")\n");
  }

  @Test
  public void equality() throws Throwable {
    new SerializableEqualityTester() {
      String version = "0.2.2";

      @Override
      protected void setupTest(API api) {
        // same version == same
        api.areDifferentThan();
        // change the version, and it's different
        version = "0.2.1";
        api.areDifferentThan();
      }

      @Override
      protected FormatterStep create() {
        String finalVersion = this.version;
        return KtLintStep.create(finalVersion, TestProvisioner.mavenCentral());
      }
    }.testEquals();
  }
}
