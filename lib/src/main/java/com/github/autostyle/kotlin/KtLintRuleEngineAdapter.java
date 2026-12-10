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

import com.github.autostyle.FormatterFunc;
import com.github.autostyle.LineEnding;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class KtLintRuleEngineAdapter implements FormatterFunc {
  private static final String PACKAGE = "io.github.ktlint.core.";
  private static final String API = PACKAGE + "rule.engine.api.";

  private final boolean script;
  private final Object engine;
  private final Object codeFactory;
  private final Method fromSnippet;
  private final Method fromSnippetWithPath;
  private final Method format;
  private final Method lint;
  private final Object approveAutocorrect;
  private final Object ignore;
  private final Class<?> function1;
  private final Object unit;
  private final KtLintReflection.LintError lintError;

  private KtLintRuleEngineAdapter(ClassLoader loader, boolean script, Map<String, String> userData)
      throws ReflectiveOperationException {
    this.script = script;
    KtLintReflection reflection = new KtLintReflection(loader);
    Class<?> provider = loader.loadClass(PACKAGE + "ruleset.standard.StandardRuleSetProvider");
    Object ruleProviders = provider.getMethod("getRuleProviders").invoke(provider.getConstructor().newInstance());
    Class<?> defaultsType = loader.loadClass(API + "EditorConfigDefaults");
    Object defaults = reflection.companionValue(defaultsType, "getEMPTY_EDITOR_CONFIG_DEFAULTS");
    Class<?> overridesType = loader.loadClass(API + "EditorConfigOverride");
    Class<?> registryType = loader.loadClass(API + "EditorConfigPropertyRegistry");
    Object registry = registryType.getConstructor(Set.class).newInstance(ruleProviders);
    Method findProperty = registryType.getMethod("find", String.class);
    Object overrides = reflection.editorConfigOverride(overridesType, "getEMPTY_EDITOR_CONFIG_OVERRIDE",
        editorConfigOptions(userData), name -> findProperty.invoke(registry, name));
    Class<?> engineType = loader.loadClass(API + "KtLintRuleEngine");
    engine = engineType.getConstructor(Set.class, defaultsType, overridesType, FileSystem.class)
        .newInstance(ruleProviders, defaults, overrides, FileSystems.getDefault());
    // The engine caches EditorConfig across instances loaded by the same classloader.
    engineType.getMethod("trimMemory").invoke(engine);

    Class<?> code = loader.loadClass(API + "Code");
    codeFactory = code.getField("Companion").get(null);
    fromSnippet = codeFactory.getClass().getMethod("fromSnippet", String.class, boolean.class);
    fromSnippetWithPath = codeFactory.getClass().getMethod("fromSnippetWithPath", String.class, Path.class);
    function1 = loader.loadClass("kotlin.jvm.functions.Function1");
    format = engineType.getMethod("format", code, boolean.class, function1, function1);
    lint = engineType.getMethod("lint", code, function1);

    Object allow = loader.loadClass(PACKAGE + "rule.engine.core.api.AutocorrectDecision")
        .getField("ALLOW_AUTOCORRECT").get(null);
    unit = loader.loadClass("kotlin.Unit").getField("INSTANCE").get(null);
    lintError = new KtLintReflection.LintError(loader.loadClass(API + "LintError"));
    approveAutocorrect = Proxy.newProxyInstance(loader, new Class<?>[]{function1}, (proxy, method, args) -> allow);
    ignore = Proxy.newProxyInstance(loader, new Class<?>[]{function1}, (proxy, method, args) -> unit);
  }

  static FormatterFunc create(ClassLoader loader, boolean script, Map<String, String> userData)
      throws ReflectiveOperationException {
    return new KtLintRuleEngineAdapter(loader, script, userData);
  }

  private static Map<String, String> editorConfigOptions(Map<String, String> userData) {
    Map<String, String> options = new TreeMap<>(userData);
    String legacyDisabled = options.remove("disabled_rules");
    String disabled = options.remove("ktlint_disabled_rules");
    if (disabled == null) {
      disabled = legacyDisabled;
    }
    if (disabled != null) {
      for (String entry : disabled.split(",")) {
        String rule = entry.trim();
        if (!rule.isEmpty()) {
          String ruleKey = rule.contains(":") ? rule.replace(':', '_') : "standard_" + rule;
          options.putIfAbsent("ktlint_" + ruleKey, "disabled");
        }
      }
    }
    return options;
  }

  @Override
  public String apply(String input) throws Throwable {
    return apply(input, new File(""));
  }

  @Override
  public String apply(String input, File source) throws Throwable {
    String result = (String) KtLintReflection.invoke(format, engine, code(input, source), true, ignore, approveAutocorrect);
    List<Object> remaining = new ArrayList<>();
    Object collectError = Proxy.newProxyInstance(function1.getClassLoader(), new Class<?>[]{function1},
        (proxy, method, args) -> {
          remaining.add(args[0]);
          return unit;
        });
    KtLintReflection.invoke(lint, engine, code(result, source), collectError);
    if (!remaining.isEmpty()) {
      throw lintError.diagnostic(remaining.get(0));
    }
    return LineEnding.toUnix(result);
  }

  private Object code(String input, File source) throws Throwable {
    if (source.getPath().isEmpty()) {
      return KtLintReflection.invoke(fromSnippet, codeFactory, input, script);
    }
    return KtLintReflection.invoke(fromSnippetWithPath, codeFactory, input, source.toPath().toAbsolutePath().normalize());
  }
}
