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

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class KtLintExperimentalAdapter {
  private static final String CORE = "com.pinterest.ktlint.core.";

  private KtLintExperimentalAdapter() {}

  static FormatterFunc create(ClassLoader loader, boolean useRuleProviders, boolean script,
      Map<String, String> userData) throws ReflectiveOperationException {
    KtLintReflection reflection = new KtLintReflection(loader);
    Class<?> providerType = loader.loadClass("com.pinterest.ktlint.ruleset.standard.StandardRuleSetProvider");
    Object provider = providerType.getConstructor().newInstance();
    Class<?> ktlintType = loader.loadClass(CORE + "KtLint");
    Object ktlint = ktlintType.getField("INSTANCE").get(null);
    Class<?> params = loader.loadClass(CORE + "KtLint$ExperimentalParams");
    Class<?> overrideType = loader.loadClass(CORE + "api.EditorConfigOverride");
    Class<?> callbackType = loader.loadClass("kotlin.jvm.functions.Function2");
    Object callback = reflection.formatCallback(callbackType, CORE + "LintError");
    Method format = ktlintType.getMethod("format", params);

    if (useRuleProviders) {
      Set<?> ruleProviders = (Set<?>) providerType.getMethod("getRuleProviders").invoke(provider);
      Class<?> defaultsType = loader.loadClass(CORE + "api.EditorConfigDefaults");
      Object defaults = reflection.companionValue(defaultsType, "getEmptyEditorConfigDefaults");
      Constructor<?> constructor = params.getConstructor(String.class, String.class, Iterable.class, Set.class,
          Map.class, callbackType, boolean.class, String.class, boolean.class, defaultsType, overrideType, boolean.class);
      Map<String, String> options = new TreeMap<>(userData);
      String disabled = options.remove("disabled_rules");
      if (disabled != null) {
        options.putIfAbsent("ktlint_disabled_rules", disabled);
      }
      List<Object> rules = new ArrayList<>();
      if (!options.isEmpty()) {
        Method createRule = loader.loadClass(CORE + "RuleProvider").getMethod("createNewRuleInstance");
        for (Object ruleProvider : ruleProviders) {
          rules.add(createRule.invoke(ruleProvider));
        }
      }
      Object overrides = editorConfigOverride(loader, reflection, overrideType, options, rules, true);
      return input -> (String) KtLintReflection.invoke(format, ktlint,
          constructor.newInstance(null, input, Collections.emptyList(), ruleProviders, Collections.emptyMap(), callback,
              script, null, false, defaults, overrides, false));
    }

    Method getRuleSet = providerType.getMethod("get");
    Object overrides = editorConfigOverride(loader, reflection, overrideType, userData,
        userData.isEmpty() ? Collections.emptyList() : (Iterable<?>) getRuleSet.invoke(provider), false);
    Constructor<?> constructor = params.getConstructor(String.class, String.class, Iterable.class,
        Map.class, callbackType, boolean.class, String.class, boolean.class, overrideType, boolean.class);
    return input -> (String) KtLintReflection.invoke(format, ktlint,
        constructor.newInstance(null, input, List.of(getRuleSet.invoke(provider)), Collections.emptyMap(), callback,
            script, null, false, overrides, false));
  }

  private static Object editorConfigOverride(ClassLoader loader, KtLintReflection reflection, Class<?> overrideType,
      Map<String, String> options, Iterable<?> rules, boolean useRuleProviders) throws ReflectiveOperationException {
    Map<String, Object> properties = new HashMap<>();
    if (!options.isEmpty()) {
      Class<?> usesProperties = loader.loadClass(CORE + "api.UsesEditorConfigProperties");
      Method getProperties = usesProperties.getMethod("getEditorConfigProperties");
      Method getType = loader.loadClass(CORE + "api.UsesEditorConfigProperties$EditorConfigProperty").getMethod("getType");
      Method getName = loader.loadClass("org.ec4j.core.model.PropertyType").getMethod("getName");
      Class<?> defaultsType = loader.loadClass(CORE + "api.DefaultEditorConfigProperties");
      Object defaults = defaultsType.getField("INSTANCE").get(null);
      if (useRuleProviders) {
        properties.put("ktlint_disabled_rules", defaultsType.getMethod("getKtlintDisabledRulesProperty").invoke(defaults));
      }
      List<Object> propertySources = new ArrayList<>();
      propertySources.add(defaults);
      rules.forEach(propertySources::add);
      for (Object source : propertySources) {
        if (usesProperties.isInstance(source)) {
          for (Object property : (Iterable<?>) getProperties.invoke(source)) {
            properties.putIfAbsent((String) getName.invoke(getType.invoke(property)), property);
          }
        }
      }
    }
    return reflection.editorConfigOverride(overrideType, "getEmptyEditorConfigOverride", options, name -> {
      Object property = properties.get(name);
      if (property == null) {
        throw new IllegalArgumentException("Unknown ktlint EditorConfig property: " + name);
      }
      return property;
    });
  }
}
