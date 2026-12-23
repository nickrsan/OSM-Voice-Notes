package org.osm.voicenotes.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Shared Gradle convention plugin for Compose Multiplatform vertical feature modules (`:feature:*`).
 * Builds upon [KmpLibraryConventionPlugin] and adds Compose Multiplatform + Compose Compiler plugins.
 */
class KmpFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("osm.kmp.library")
                apply("org.jetbrains.compose")
                apply("org.jetbrains.kotlin.plugin.compose")
            }
        }
    }
}
