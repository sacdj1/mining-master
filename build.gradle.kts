plugins {
    alias(libs.plugins.fabric.loom)
}

val archivesBaseName = providers.gradleProperty("archives_base_name").get()
val mavenGroup = providers.gradleProperty("maven_group").get()

base {
    archivesName = archivesBaseName
    version = libs.versions.mod.version.get()
    group = mavenGroup
}

repositories {
    // Asteroid has no public Maven artifact: the installed asteroid-0.4.3.jar is copied into mavenLocal.
    mavenLocal()
    maven {
        name = "meteor-maven"
        url = uri("https://maven.meteordev.org/releases")
    }
    maven {
        name = "meteor-maven-snapshots"
        url = uri("https://maven.meteordev.org/snapshots")
    }
}

dependencies {
    // Fabric
    minecraft(libs.minecraft)
    implementation(libs.fabric.loader)

    // Meteor
    implementation(libs.meteor.client)
    // Bundled inside Asteroid at runtime; the local jar has no POM, so add it for compiling.
    compileOnly("meteordevelopment:orbit:0.2.4")
    compileOnly("meteordevelopment:discord-ipc:1.1")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }
}

fun toMinecraftCompat(version: String): String {
    val stable = Regex("""^(\d{2})\.([1-9]\d*)(?:\.(\d+))?$""")

    stable.matchEntire(version)?.let {
        val (year, drop, _) = it.destructured
        return "~$year.$drop"
    }

    val pre = Regex("""^(\d{2})\.([1-9]\d*)-pre[-.](\d+)$""")
    pre.matchEntire(version)?.let {
        return version.replace("-pre-", "-pre.")
    }

    val rc = Regex("""^(\d{2})\.([1-9]\d*)-rc[-.](\d+)$""")
    rc.matchEntire(version)?.let {
        return version.replace("-rc-", "-rc.")
    }

    return version
}

tasks {
    processResources {
        val propertyMap = mapOf(
            "version" to project.version,
            "minecraft_version" to toMinecraftCompat(libs.versions.minecraft.get()),
            "jdk_version" to libs.versions.jdk.get(),
        )

        inputs.properties(propertyMap)
        filesMatching("fabric.mod.json") {
            expand(propertyMap)
        }
    }

    jar {
        inputs.property("archivesName", archivesBaseName)

        from("LICENSE") {
            rename { "${it}_$archivesBaseName" }
        }
    }

    withType<JavaCompile>().configureEach {
        options.compilerArgs.addAll(
            listOf(
                "-Xlint:deprecation",
                "-Xlint:unchecked"
            )
        )
    }
}


// Every module must say where it works with @Works(Works.Where.MiningMasters / DiamondFire / Anywhere):
// Module Marks shows ⛏ / 🔥 / nothing from it. The build fails if a module class has none (inherited counts).
fun modulesWithoutWorks(root: File): List<String> {
    val classDecl = Regex("""(?m)^(?:public\s+)?(abstract\s+)?class\s+(\w+)\s+extends\s+([\w.]+)""")
    val worksAbove = Regex("""@Works\(\s*Works\.Where\.\w+\s*\)\s*(?:@\w+(?:\([^)]*\))?\s*)*$""")
    val parent = HashMap<String, String>()
    val isAbstract = HashSet<String>()
    val annotated = HashSet<String>()
    val fileOf = HashMap<String, String>()
    root.walkTopDown().filter { it.isFile && it.name.endsWith(".java") }.forEach { f ->
        val text = f.readText()
        for (m in classDecl.findAll(text)) {
            val name = m.groupValues[2]
            parent[name] = m.groupValues[3].substringAfterLast('.')
            if (m.groupValues[1].isNotEmpty()) isAbstract.add(name)
            if (worksAbove.containsMatchIn(text.substring(0, m.range.first).takeLast(300))) annotated.add(name)
            fileOf[name] = f.relativeTo(root).path
        }
    }
    val out = ArrayList<String>()
    for (name in parent.keys) {
        if (name in isAbstract) continue
        var c: String? = name
        var module = false
        var works = false
        var steps = 0
        while (c != null && steps++ < 20) {
            if (c == "Module") { module = true; break }
            if (c in annotated) works = true
            c = parent[c]
        }
        if (module && !works) out.add("  - " + name + " (" + fileOf[name] + ")")
    }
    return out.sorted()
}

val checkModuleWhere by tasks.registering {
    group = "verification"
    description = "Fails if a module class has no @Works annotation (where it works)."
    val root = file("src/main/java")
    inputs.dir(root)
    doLast {
        val missing = modulesWithoutWorks(root)
        if (missing.isNotEmpty()) throw GradleException(
            "These modules don't say where they work. Put one of these right above the class:\n" +
            "  @Works(Works.Where.MiningMasters)  only on the Mining Masters plot (shows a pickaxe mark)\n" +
            "  @Works(Works.Where.DiamondFire)    only on DiamondFire, any plot (shows a fire mark)\n" +
            "  @Works(Works.Where.Anywhere)       works on any server (no mark)\n" +
            missing.joinToString("\n"))
    }
}
tasks.named("compileJava") { dependsOn(checkModuleWhere) }
