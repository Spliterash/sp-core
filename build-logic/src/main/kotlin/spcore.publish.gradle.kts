import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.GradlePlugin
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar

plugins {
    id("com.vanniktech.maven.publish")
    id("org.jetbrains.dokka")
}

val shared = spCoreProperties()
val repoUrl: String = shared.getProperty("spcore.repoUrl")

mavenPublishing {
    publishToMavenCentral()
    // Key and credentials come only from ORG_GRADLE_PROJECT_* environment variables or ~/.gradle/gradle.properties.
    signAllPublications()
    coordinates(shared.getProperty("group"), project.name, shared.getProperty("version"))
    // java-gradle-plugin must be applied before this convention.
    // com.gradle.plugin-publish adds its own javadoc and sources jars to the plugin; the plugin build puts Dokka output into them.
    configure(
        if (project.plugins.hasPlugin("java-gradle-plugin")) GradlePlugin(JavadocJar.None(), SourcesJar.None())
        else KotlinJvm(JavadocJar.Dokka("dokkaGeneratePublicationHtml"), SourcesJar.Sources()),
    )
    pom {
        name = project.name
        description = provider { project.description ?: "sp-core: ${project.name}" }
        url = repoUrl
        licenses {
            license {
                name = "Apache-2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "repo"
            }
        }
        developers {
            developer {
                id = "spliterash"
                name = "Spliterash"
                url = "https://github.com/Spliterash"
            }
        }
        scm {
            url = repoUrl
            connection = "scm:git:${repoUrl}.git"
            developerConnection = "scm:git:${repoUrl}.git"
        }
    }
}
