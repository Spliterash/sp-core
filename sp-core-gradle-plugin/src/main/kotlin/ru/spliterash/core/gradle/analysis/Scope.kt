package ru.spliterash.core.gradle.analysis

/** Everything the analysis reads: the classes of the project and of the sp-core artifacts. */
internal class Scope(val artifacts: List<Artifact>) {
    val index: ClassIndex = ClassIndex(artifacts.flatMap { it.classes })
    val fragments: List<Fragment> get() = artifacts.flatMap { it.fragments }
}
