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
import com.github.autostyle.FormatterStep;
import com.github.autostyle.JarState;
import com.github.autostyle.Provisioner;

import java.io.IOException;
import java.io.Serializable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wraps up [ktlint](https://github.com/pinterest/ktlint) as a FormatterStep. */
public class KtLintStep {
  // prevent direct instantiation
  private KtLintStep() {}

  private static final Pattern VERSION_MATCHER = Pattern.compile("0\\.(\\d+)\\.\\d+");
  private static final String DEFAULT_VERSION = "0.36.0";
  static final String NAME = "ktlint";
  static final String PACKAGE_PRE_0_32 = "com.github.shyiko";
  static final String PACKAGE = "com.pinterest";
  static final String MAVEN_COORDINATE_PRE_0_32 = PACKAGE_PRE_0_32 + ":ktlint:";
  static final String MAVEN_COORDINATE = PACKAGE + ":ktlint:";

  public static FormatterStep create(Provisioner provisioner) {
    return create(defaultVersion(), provisioner);
  }

  public static FormatterStep create(String version, Provisioner provisioner) {
    return create(version, provisioner, Collections.emptyMap());
  }

  public static FormatterStep create(String version, Provisioner provisioner, Map<String, String> userData) {
    return create(version, provisioner, false, userData);
  }

  public static FormatterStep createForScript(String version, Provisioner provisioner) {
    return create(version, provisioner, true, Collections.emptyMap());
  }

  public static FormatterStep createForScript(String version, Provisioner provisioner, Map<String, String> userData) {
    return create(version, provisioner, true, userData);
  }

  public static FormatterStep create(String version, Provisioner provisioner, boolean isScript, Map<String, String> userData) {
    Objects.requireNonNull(version, "version");
    Objects.requireNonNull(provisioner, "provisioner");
    return FormatterStep.createLazy(NAME,
        () -> new State(version, provisioner, isScript, userData),
        State::createFormat);
  }

  public static String defaultVersion() {
    return DEFAULT_VERSION;
  }

  /** Returns whether this version reads EditorConfig files associated with the formatted source. */
  public static boolean usesEditorConfig(String version) {
    return version.startsWith("2.");
  }

  private static void initializeJavaVersion(ClassLoader classLoader) throws ReflectiveOperationException {
    Runtime.Version runtime = Runtime.version();
    if (runtime.feature() < 25) {
      return;
    }
    Class<?> javaVersion;
    try {
      javaVersion = classLoader.loadClass("org.jetbrains.kotlin.com.intellij.util.lang.JavaVersion");
    } catch (ClassNotFoundException e) {
      return;
    }
    synchronized (javaVersion) {
      try {
        javaVersion.getMethod("current").invoke(null);
      } catch (InvocationTargetException e) {
        Throwable cause = e.getCause();
        if (!(cause instanceof IllegalArgumentException)
            || !Objects.equals(cause.getMessage(), System.getProperty("java.version"))) {
          throw e;
        }
        // Older IntelliJ parsers reject feature versions 25 and higher. Seed their classloader-local cache.
        Object version = javaVersion.getMethod("compose", int.class, int.class, int.class, int.class, boolean.class)
            .invoke(null, runtime.feature(), runtime.interim(), runtime.update(),
                runtime.build().orElse(0), runtime.pre().isPresent());
        Field current = javaVersion.getDeclaredField("current");
        current.setAccessible(true);
        current.set(null, version);
      }
    }
  }

  static final class State implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Are the files being linted Kotlin script files. */
    private final boolean isScript;
    private final String pkg;
    /** The jar that contains the eclipse formatter. */
    final JarState jarState;
    private final TreeMap<String, String> userData;
    private final boolean useParams;
    private final int minorVersion;
    private final boolean useRuleEngine;

    State(String version, Provisioner provisioner, boolean isScript, Map<String, String> userData) throws IOException {
      this.userData = new TreeMap<>(userData);
      String coordinate;
      Matcher matcher = VERSION_MATCHER.matcher(version);
      this.minorVersion = matcher.matches() ? Integer.parseInt(matcher.group(1)) : -1;
      this.useRuleEngine = usesEditorConfig(version);
      if (minorVersion >= 0 && minorVersion < 32) {
        coordinate = MAVEN_COORDINATE_PRE_0_32;
        this.pkg = PACKAGE_PRE_0_32;
      } else {
        coordinate = MAVEN_COORDINATE;
        this.pkg = PACKAGE;
      }
      this.useParams = minorVersion >= 34;
      this.jarState = useRuleEngine
          ? JarState.from(List.of("io.github.ktlint.core:ktlint-rule-engine:" + version,
              "io.github.ktlint.core:ktlint-ruleset-standard:" + version), provisioner)
          : JarState.from(coordinate + version, provisioner);
      this.isScript = isScript;
    }

    FormatterFunc createFormat() throws Exception {
      ClassLoader classLoader = jarState.getClassLoader();
      if (useRuleEngine) {
        return KtLintRuleEngineAdapter.create(classLoader, isScript, userData);
      }
      initializeJavaVersion(classLoader);
      if (minorVersion == 46 || minorVersion == 47) {
        return KtLintExperimentalAdapter.create(classLoader, minorVersion == 47, isScript, userData);
      }

      // String KtLint::format(String input, Iterable<RuleSet> rules, Function2 errorCallback)

      // first, we get the standard rules
      Class<?> standardRuleSetProviderClass = classLoader.loadClass(pkg + ".ktlint.ruleset.standard.StandardRuleSetProvider");
      Object standardRuleSet = standardRuleSetProviderClass.getMethod("get").invoke(standardRuleSetProviderClass.newInstance());
      Iterable<?> ruleSets = Collections.singletonList(standardRuleSet);

      // next, we create an error callback which throws an assertion error when the format is bad
      Class<?> function2Interface = classLoader.loadClass("kotlin.jvm.functions.Function2");
      Object formatterCallback = new KtLintReflection(classLoader)
          .formatCallback(function2Interface, pkg + ".ktlint.core.LintError");

      // grab the KtLint singleton
      Class<?> ktlintClass = classLoader.loadClass(pkg + ".ktlint.core.KtLint");
      Object ktlint = ktlintClass.getDeclaredField("INSTANCE").get(null);
      FormatterFunc formatterFunc;
      if (useParams) {
        //
        // In KtLint 0.34+ there is a new "format(params: Params)" function. We create an
        // instance of the Params class with our configuration and invoke it here.
        //

        // grab the Params class
        Class<?> paramsClass = classLoader.loadClass(pkg + ".ktlint.core.KtLint$Params");
        // and its constructor
        Constructor<?> constructor = paramsClass.getConstructor(
            /* fileName, nullable */ String.class,
            /* text */ String.class,
            /* ruleSets */ Iterable.class,
            /* userData */ Map.class,
            /* callback */ function2Interface,
            /* script */ boolean.class,
            /* editorConfigPath, nullable */ String.class,
            /* debug */ boolean.class);
        Method formatterMethod = ktlintClass.getMethod("format", paramsClass);
        formatterFunc = input -> {
          try {
            Object params = constructor.newInstance(
                /* fileName, nullable */ null,
                /* text */ input,
                /* ruleSets */ ruleSets,
                /* userData */ userData,
                /* callback */ formatterCallback,
                /* script */ isScript,
                /* editorConfigPath, nullable */ null,
                /* debug */ false);
            return (String) formatterMethod.invoke(ktlint, params);
          } catch (InvocationTargetException e) {
            throw e.getCause();
          }
        };
      } else {
        // and its format method
        String formatterMethodName = isScript ? "formatScript" : "format";
        Method formatterMethod = ktlintClass.getMethod(formatterMethodName, String.class, Iterable.class, Map.class, function2Interface);
        formatterFunc = input -> {
          try {
            return (String) formatterMethod.invoke(ktlint, input, ruleSets, userData, formatterCallback);
          } catch (InvocationTargetException e) {
            throw e.getCause();
          }
        };
      }

      return formatterFunc;
    }
  }
}
