plugins {
    id("com.android.application") version "9.1.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("com.google.devtools.ksp") version "2.3.5" apply false
}

// Configuration/dry-run only: block the Android artifact task graph before any tasks run.
// Release enablement needs separately reviewed evidence and is deliberately not a CLI flag.
gradle.taskGraph.whenReady {
    val artifactTask = Regex(
        "(?:assemble|bundle|package|sign|validateSigning|install|uninstall|publish|connected)[A-Z].*(?:Debug|Release|AndroidTest).*|" +
        "(?:assemble|bundle|package|sign|validateSigning|install|uninstall|publish|connected)(?:Debug|Release).*"
    )
    val blocked = allTasks.filter {
        it.project.path in setOf(":app", ":provider-companion") &&
            (it.name in setOf("assemble", "bundle", "build") ||
                (artifactTask.matches(it.name) &&
                    !Regex("package(?:Debug|Release)(?:AndroidTest)?Resources").matches(it.name) &&
                    !Regex("bundle(?:Debug|Release|DebugAndroidTest)ClassesTo(?:Compile|Runtime)Jar").matches(it.name)))
    }
    check(blocked.isEmpty()) {
        "Installation packages are locked for this checkpoint. Blocked: " +
            blocked.joinToString { it.path } + ". See docs/release-evidence.md."
    }
}

// Coordinates from actual resolved production runtime classpaths, not a hand-maintained list.
tasks.register("releaseDependencyInventory") {
    val destination = layout.buildDirectory.file("reports/security/runtime-dependencies.json")
    outputs.file(destination)
    outputs.upToDateWhen { false }
    doLast {
        val result = mapOf(
            "schema" to 1,
            "modules" to listOf(":app", ":provider-companion").associateWith { name ->
                val graph = project(name).configurations.getByName("releaseRuntimeClasspath")
                    .incoming.resolutionResult
                val components = graph.allComponents
                val unresolved = graph.allDependencies
                    .filterIsInstance<org.gradle.api.artifacts.result.UnresolvedDependencyResult>()
                check(unresolved.isEmpty()) { "Runtime classpath resolution failed for $name" }
                components.mapNotNull {
                    val id = it.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier
                    id?.let { value ->
                        mapOf("group" to value.group, "artifact" to value.module, "version" to value.version)
                    }
                }.distinct().sortedBy { "${it["group"]}:${it["artifact"]}:${it["version"]}" }
            },
        )
        val output = destination.get().asFile
        output.parentFile.mkdirs()
        output.writeText(groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(result)) + "\n")
        logger.lifecycle("Wrote release runtime dependency inventory: ${output.relativeTo(rootDir)}")
    }
}

// Resolve the dependency AARs once for the source-only ARM64 audit. The local index
// contains runner paths and is not published; the audit report contains coordinates only.
tasks.register("releaseNativeInputInventory") {
    val index = layout.buildDirectory.file("intermediates/source-native/input-aars.json")
    outputs.file(index)
    outputs.upToDateWhen { false }
    doLast {
        val modules = listOf(":app", ":provider-companion").associateWith { name ->
            project(name).configurations.getByName("releaseRuntimeClasspath")
                .resolvedConfiguration.resolvedArtifacts.filter { it.extension == "aar" }
                .sortedBy { it.moduleVersion.id.toString() }
                .map { mapOf("coordinate" to it.moduleVersion.id.toString(), "path" to it.file.absolutePath) }
        }
        val out = index.get().asFile
        out.parentFile.mkdirs()
        out.writeText(groovy.json.JsonOutput.toJson(modules))
    }
}
