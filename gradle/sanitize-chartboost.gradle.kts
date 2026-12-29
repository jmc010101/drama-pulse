import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.artifacts.transform.CacheableTransform
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

// Chartboost 5.3.0 accidentally ships an app-level output directive in its
// consumer rules. R8 resolves that path inside Gradle's immutable AAR cache.
// Transform a copy of the AAR; never edit an existing Gradle cache workspace.
@CacheableTransform
abstract class SanitizeChartboost : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val input = inputArtifact.get().asFile
        if (input.name != "chartboost-mediation-sdk-5.3.0.aar") {
            outputs.file(input)
            return
        }

        ZipFile(input).use { source ->
            ZipOutputStream(outputs.file(input.name).outputStream()).use { target ->
                source.entries().asSequence().forEach { entry ->
                    target.putNextEntry(ZipEntry(entry.name).apply { time = 0L })
                    if (!entry.isDirectory) {
                        source.getInputStream(entry).use { content ->
                            if (entry.name == "proguard.txt") {
                                val unsafeRule = "-printmapping build/outputs/mapping/release/mapping.txt"
                                val rules = content.bufferedReader().readText().lines()
                                check(rules.count { it.trim() == unsafeRule } == 1) {
                                    "Chartboost 5.3.0 consumer rules changed; review the mapping workaround"
                                }
                                target.write(rules.filterNot { it.trim() == unsafeRule }
                                    .joinToString("\n").toByteArray(Charsets.UTF_8))
                            } else {
                                content.copyTo(target)
                            }
                        }
                    }
                    target.closeEntry()
                }
            }
        }
    }
}

val sanitized = Attribute.of("com.shortdrama.chartboost-sanitized", Boolean::class.javaObjectType)
val artifactType = ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE

dependencies {
    artifactTypes.maybeCreate("aar").attributes.attribute(sanitized, false)
    registerTransform(SanitizeChartboost::class) {
        from.attribute(artifactType, "aar").attribute(sanitized, false)
        to.attribute(artifactType, "aar").attribute(sanitized, true)
    }
}

configurations.configureEach {
    if (isCanBeResolved) {
        attributes.attribute(sanitized, true)
    }
}
