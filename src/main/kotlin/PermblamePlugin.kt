package io.github.z00mggwp.permblame

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

class PermblamePlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.plugins.withId("com.android.application") { addTasks(project) }
        project.afterEvaluate {
            if (!plugins.hasPlugin("com.android.application")) {
                throw GradleException("permblame belongs into the module of the app, where com.android.application is. $path is not one.")
            }
        }
    }

    private fun addTasks(project: Project) {
        val all = project.tasks.register("permissions") {
            group = "permblame"
            description = "Shows which library brought each permission into the release app"
        }
        val check = project.tasks.register("checkPermissions") {
            group = "verification"
            description = "Fails when the release app asks for something that is not in permissions.txt"
        }
        val save = project.tasks.register("savePermissions") {
            group = "permblame"
            description = "Writes what the release app asks for to permissions.txt"
        }
        project.tasks.matching { it.name == "check" }.configureEach { dependsOn(check) }

        val components = project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
        components.onVariants { variant ->
            val name = variant.name.replaceFirstChar { it.uppercase() }
            val manifests = variant.runtimeConfiguration.incoming.artifactView {
                attributes.attribute(Attribute.of("artifactType", String::class.java), "android-manifest")
            }.artifacts
            val graph = variant.runtimeConfiguration.incoming.resolutionResult.rootComponent
            // With flavors there are several. Each has its own file then.
            val file = project.layout.projectDirectory.file(if (variant.name == "release") "permissions.txt" else "permissions-${variant.name}.txt")
            val end = if (variant.name == "release") "" else "-${variant.name}"
            val json = project.providers.gradleProperty("permblame.json").map { it.removeSuffix(".json") + end + ".json" }

            fun register(prefix: String, what: Mode) = project.tasks.register(prefix + name, PermblameTask::class.java) {
                group = "permblame"
                description = "${what.text} (${variant.name})"
                mode.set(what)
                variantName.set(variant.name)
                merged.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                own.from(project.fileTree("src") { include("*/AndroidManifest.xml") })
                libraryFiles.from(manifests.artifactFiles)
                libraries.set(manifests.resolvedArtifacts.zip(graph) { found, root -> describe(found, root) })
                saved.set(file)
                saveTask.set("savePermissions$name")
                jsonOutput.set(project.layout.projectDirectory.file(json))
                sourceSets.set(listOfNotNull("main", variant.buildType, variant.flavorName?.takeIf { it.isNotEmpty() }, variant.name) + variant.productFlavors.map { it.second })
            }

            val show = register("permissions", Mode.SHOW)
            val verify = register("checkPermissions", Mode.CHECK)
            val write = register("savePermissions", Mode.SAVE)
            if (variant.buildType == "release") {
                all.configure { dependsOn(show) }
                check.configure { dependsOn(verify) }
                save.configure { dependsOn(write) }
            }
        }
    }
}

enum class Mode(val text: String) {
    SHOW("Shows who asked for each permission"),
    CHECK("Compares the permissions with the saved ones"),
    SAVE("Saves the permissions"),
}

/** One line for each library, because the task has to be stored by the configuration cache: name, path and file */
private fun describe(found: Set<ResolvedArtifactResult>, root: ResolvedComponentResult): List<String> {
    // The shortest way from the app to each library
    val cameFrom = HashMap<ComponentIdentifier, ComponentIdentifier?>()
    cameFrom[root.id] = null
    val queue = ArrayDeque(listOf(root))
    while (queue.isNotEmpty()) {
        val here = queue.removeFirst()
        for (d in here.dependencies) {
            // A platform or a constraint brings nothing in
            if (d !is ResolvedDependencyResult || d.isConstraint || d.selected.id in cameFrom) continue
            cameFrom[d.selected.id] = here.id
            queue.add(d.selected)
        }
    }
    return found.map { artifact ->
        val id = artifact.id.componentIdentifier
        val path = generateSequence(id) { cameFrom[it] }.takeWhile { it != root.id }.map { it.short() }.toList().reversed()
        (listOf(artifact.file.path, id.short()) + path).joinToString("\t")
    }
}

private fun ComponentIdentifier.short() = when (this) {
    is ModuleComponentIdentifier -> "$group:$module:$version"
    is ProjectComponentIdentifier -> "your module $projectPath"
    else -> displayName
}

@DisableCachingByDefault(because = "It is only reading a few small files")
abstract class PermblameTask : DefaultTask() {
    @get:Input abstract val mode: Property<Mode>
    @get:Input abstract val variantName: Property<String>
    @get:Input abstract val saveTask: Property<String>
    @get:Input abstract val sourceSets: ListProperty<String>
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val merged: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val own: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val libraryFiles: ConfigurableFileCollection
    @get:Internal abstract val libraries: ListProperty<String>
    @get:Internal abstract val saved: RegularFileProperty
    @get:Internal abstract val jsonOutput: RegularFileProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val ownRequests = own.files.filter { it.parentFile.name in sourceSets.get() }.flatMap { readManifest(it) }.toSet()
        val found = libraries.get().map { text ->
            val parts = text.split("\t")
            Library(parts[1], parts.drop(2), readManifest(File(parts[0])))
        }
        val lines = whoAsked(readManifest(merged.get().asFile), ownRequests, found)
        val file = saved.get().asFile
        when (mode.get()) {
            Mode.SHOW -> {
                val out = jsonOutput.orNull?.asFile
                if (out != null) {
                    out.parentFile?.mkdirs()
                    out.writeText(toJson(lines, variantName.get()))
                    logger.quiet("Wrote JSON report to ${out.path}.")
                } else {
                    logger.quiet(report(lines, variantName.get()).trimEnd())
                }
            }
            Mode.SAVE -> {
                file.writeText(toFile(lines.map { it.request }.toSet()))
                logger.quiet("Saved ${lines.size} entries to ${file.name}. Keep it in git.")
            }
            Mode.CHECK -> check(file, lines)
        }
    }

    private fun check(file: File, lines: List<Line>) {
        if (!file.exists()) {
            throw GradleException("There is no ${file.name} yet. Look at the permissions with permissions${saveTask.get().removePrefix("savePermissions")}, then run ${saveTask.get()}.")
        }
        val changes = difference(fromFile(file.readText()), lines) ?: return
        throw GradleException("The ${variantName.get()} app does not ask for the same as before:\n\n$changes\nIf that is what you want, run ${saveTask.get()}.")
    }
}
