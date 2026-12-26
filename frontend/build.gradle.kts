plugins {
    base
}

val npm = providers.environmentVariable("PATH").map { path ->
    val name = if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm"
    path.split(File.pathSeparator).map { File(it, name) }.firstOrNull { it.canExecute() }?.absolutePath ?: name
}.getOrElse("npm")

val npmCi = tasks.register<Exec>("npmCi") {
    group = "build"
    description = "Installs npm dependencies from package-lock.json"
    commandLine(npm, "ci", "--no-audit", "--no-fund")
    inputs.files("package.json", "package-lock.json")
    outputs.dir("node_modules")
}

val npmBuild = tasks.register<Exec>("npmBuild") {
    group = "build"
    description = "Type-checks and builds the frontend into dist/"
    dependsOn(npmCi)
    commandLine(npm, "run", "build")
    inputs.files("package.json", "package-lock.json", "index.html", "vite.config.ts", "tsconfig.json")
    inputs.dir("src")
    inputs.dir("public")
    outputs.dir("dist")
}

tasks.assemble {
    dependsOn(npmBuild)
}

tasks.clean {
    delete("dist")
}
