// sp-core-example consumes the sp-core plugin like any application: the plugin adds the processor and the annotations by
// their published coordinates, and inside this build those coordinates are replaced by the local projects.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("io.github.spliterash.spcore:sp-core-ksp")).using(project(":sp-core-ksp"))
        substitute(module("io.github.spliterash.spcore:sp-core-annotations")).using(project(":sp-core-annotations"))
    }
}
