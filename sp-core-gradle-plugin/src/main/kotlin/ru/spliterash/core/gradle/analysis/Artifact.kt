package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.tree.ClassNode

/** One analysed artifact: a project output directory or a jar. */
internal class Artifact(val name: String, val classes: List<ClassNode>, val fragments: List<Fragment>, val indexes: List<String>)
