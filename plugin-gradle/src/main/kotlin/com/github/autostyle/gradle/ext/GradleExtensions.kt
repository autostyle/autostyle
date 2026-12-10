/*
 * Copyright 2019 Vladimir Sitnikov <sitnikov.vladimir@gmail.com>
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
package com.github.autostyle.gradle.ext

import com.github.autostyle.Provisioner
import org.gradle.api.Project
import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.attributes.java.TargetJvmEnvironment
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.util.GradleVersion

fun Project.asProvisioner() =
    Provisioner { withTransitives: Boolean, mavenCoords: Collection<String> ->
        try {
            val dependencies = project.dependencies
            val deps = mavenCoords
                .map { dependencies.create(it) }
                .toTypedArray()
            project.configurations.detachedConfiguration(*deps).apply {
                description = mavenCoords.toString()
                isTransitive = withTransitives
                attributes {
                    attribute(
                        Bundling.BUNDLING_ATTRIBUTE,
                        project.objects.named(Bundling::class.java, Bundling.EXTERNAL)
                    )
                    attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category::class.java, Category.LIBRARY))
                    attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements::class.java, LibraryElements.JAR))
                    attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage::class.java, Usage.JAVA_RUNTIME))
                    attribute(
                        TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                        objects.named(TargetJvmEnvironment::class.java, TargetJvmEnvironment.STANDARD_JVM)
                    )
                }
            }.resolve()
        } catch (e: Exception) {
            logger.info("Failed to resolve dependencies for Autostyle. Please add relevant buildscript { repositories { ... } } to $project: $e")
            throw e
        }
    }

val gradleGe51 = GradleVersion.current() >= GradleVersion.version("5.1")

fun <T : Any> Property<T>.conv(v: T) = if (gradleGe51) convention(v) else apply { set(v) }
fun <T : Any> Property<T>.conv(v: Provider<out T>) = if (gradleGe51) convention(v) else apply { set(v) }

fun <T : Any> ListProperty<T>.conv(v: Iterable<T>) = if (gradleGe51) convention(v) else apply { set(v) }
fun <T : Any> ListProperty<T>.conv(v: Provider<out Iterable<T>>) = if (gradleGe51) convention(v) else apply { set(v) }

fun <K : Any, V : Any> MapProperty<K, V>.conv(v: Map<K, V>) = if (gradleGe51) convention(v) else apply { set(v) }
fun <K : Any, V : Any> MapProperty<K, V>.conv(v: Provider<out Map<K, V>>) = if (gradleGe51) convention(v) else apply { set(v) }
