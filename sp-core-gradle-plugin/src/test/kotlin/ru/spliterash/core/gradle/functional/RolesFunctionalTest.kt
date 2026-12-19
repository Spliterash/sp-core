package ru.spliterash.core.gradle.functional

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.gradle.SpCoreVersion
import java.io.File

class RolesFunctionalTest {
    private val index = RolesFunctionalTest::class.java.getResource("/roles/index.json")!!.readText().replace("@VERSION@", SpCoreVersion.VALUE)

    /** An application whose module declares the Account entity (a hand-written index, as the KSP step would write it). */
    private fun project(vararg extra: Pair<String, String>): TestProject {
        val project = TestProject().settings("economy")
            .file("build.gradle.kts", "plugins { id(\"io.github.spliterash.spcore.application\") }\ndependencies {\n    implementation(project(\":economy\"))\n    ${LocalJars.stubsDependency}\n}")
            .file("economy/build.gradle.kts", "plugins { id(\"io.github.spliterash.spcore\") }")
            .file("economy/src/main/resources/META-INF/sp-core/index/fixture.json", index)
            .file("economy/src/main/kotlin/economy/Marker.kt", "package economy\nclass Marker")
        extra.forEach { (path, text) -> project.file(path, text) }
        return project
    }

    private fun File.generated(name: String) = File(this, "build/generated/sp-core/resources/META-INF/sp-core/$name")

    @Test
    fun `roles with errors in two files, a security annotation and no more than that fail the build with one report`() {
        val project = project(
            "src/main/resources/roles/anonymous.yml" to "role: anonymous\ngrants:\n  Account:\n    list: true\n    list: true\n",
            "src/main/resources/roles/user.yml" to "role: users\ngrants:\n  Account:\n    read: \"acount.id == \$currentAccountId\"\n",
            "src/main/kotlin/app/Guarded.kt" to "package app\nimport org.springframework.security.access.prepost.PreAuthorize\nclass Guarded { @PreAuthorize(\"x\") fun run() {} }",
            "src/main/kotlin/org/springframework/security/access/prepost/PreAuthorize.kt" to "package org.springframework.security.access.prepost\nannotation class PreAuthorize(val value: String)",
        )
        val result = project.buildAndFail("spCoreAssembleSchema")
        val out = result.output
        assertTrue("roles/anonymous.yml:5:5: the key 'list' is given twice" in out, out)
        assertTrue("roles/user.yml:1:7: the role is 'users' but the file is named 'user.yml'" in out, out)
        assertTrue("roles/user.yml:4:" in out && "has no field 'acount'" in out, out)
        assertTrue("class app.Guarded, method run: @PreAuthorize is forbidden" in out, out)
    }

    @Test
    fun `correct roles pass, the policy is in the manifest and the second build changes nothing`() {
        val project = project(
            "src/main/resources/roles/anonymous.yml" to "role: anonymous\ngrants:\n  Account:\n    list: true\n    read: level >= 1\n",
            "src/main/resources/roles/admin.yml" to "role: admin\nextends: [anonymous]\ngrants:\n  Account:\n    read: true\n    fields:\n      mail:\n        read: true\n",
        )
        val first = project.build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.SUCCESS, first.task(":spCoreAssembleSchema")!!.outcome, first.output)
        val manifest = project.dir.generated("manifest.json").readText()
        assertTrue("\"policy\":{\"catalogHash\":\"" in manifest && "\"name\":\"admin\"" in manifest && "\"key\":\"Account.fields.mail.read\"" in manifest, manifest)
        val before = manifest
        val second = project.build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(":spCoreAssembleSchema")!!.outcome, second.output)
        assertEquals(before, project.dir.generated("manifest.json").readText())
        // A change of a role reruns the task.
        project.file("src/main/resources/roles/anonymous.yml", "role: anonymous\ngrants:\n  Account:\n    list: true\n")
        assertEquals(TaskOutcome.SUCCESS, project.build("spCoreAssembleSchema").task(":spCoreAssembleSchema")!!.outcome)
    }

    @Test
    fun `a mutation with no permission fails the build with its name`() {
        val project = project("src/main/resources/graphql/extra.graphqls" to "type Mutation { launch: Boolean }\n")
        val out = project.buildAndFail("spCoreAssembleSchema").output
        assertTrue("Mutation.launch" in out, out)
    }
}
