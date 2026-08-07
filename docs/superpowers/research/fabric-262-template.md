# Fabric mod scaffold for Minecraft Java Edition 26.2

Research date: 2026-08-07. Every value below was fetched live; nothing is from model memory.

Each section is labeled **CONFIRMED** (with the source URL the value was read from) or **INFERRED**
(with what would confirm it).

---

## 0. The headline change: Minecraft is no longer obfuscated

**CONFIRMED** — https://fabricmc.net/2026/03/14/261.html and https://docs.fabricmc.net/develop/loom/

This is the single most important fact for project setup, and it invalidates essentially every
pre-26.1 build.gradle template:

> "26.1 is the first version of Minecraft to not be obfuscated."

Consequences that show up directly in the scaffold:

| Pre-26.1 | 26.1 and later |
| --- | --- |
| plugin `net.fabricmc.fabric-loom` (old) or `fabric-loom` | plugin `net.fabricmc.fabric-loom` (new, non-remapping) |
| `mappings loom.officialMojangMappings()` or a yarn `mappings` line | **no `mappings` line at all** |
| `modImplementation` / `modCompileOnly` | `implementation` / `compileOnly` |
| `remapJar` | `jar` |

Loom now ships under three plugin IDs (**CONFIRMED** — https://docs.fabricmc.net/develop/loom/):

- `net.fabricmc.fabric-loom` — non-obfuscated versions, i.e. Minecraft 26.1+. **Use this one.**
- `net.fabricmc.fabric-loom-remap` — obfuscated versions, Minecraft 1.21.11 or earlier.
- `fabric-loom` — legacy ID, backwards compatibility only.

Yarn is deprecated and no longer officially supported by Fabric
(**CONFIRMED** — https://fabricmc.net/2026/03/14/261.html). There is no yarn version string for
26.2 to record, and the template offers no mappings choice because there is nothing to choose.

Related rename that trips people up: Mojang renamed `ResourceLocation` to `Identifier` in 1.21.11,
so the class is now `net.minecraft.resources.Identifier` — Mojang's package, Yarn's class name
(**CONFIRMED** — the import in `ExampleMod.java` on the 26.2 branch, corroborated by
https://github.com/neoforged/.github/blob/main/primers/1.21.11/index.md).

---

## 1. Version strings

**CONFIRMED** — https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradle.properties

| Component | Exact string | Source |
| --- | --- | --- |
| Minecraft | `26.2` | example-mod `gradle.properties` |
| Fabric Loader | `0.19.3` | example-mod `gradle.properties`; https://meta.fabricmc.net/v2/versions/loader/26.2 lists `0.19.3` as newest |
| Fabric API | `0.156.0+26.2` | example-mod `gradle.properties`; newest on Modrinth, published `2026-07-28T09:57:10.795527Z` |
| Loom (as templated) | `1.17-SNAPSHOT` | example-mod `gradle.properties` |
| Loom (newest stable) | `1.17.18` | `<release>` in https://maven.fabricmc.net/net/fabricmc/fabric-loom/maven-metadata.xml |
| Gradle | `9.5.1` | example-mod `gradle/wrapper/gradle-wrapper.properties` |
| Java | `25` | `options.release = 25`, and `"java": ">=25"` in `fabric.mod.json` |
| Yarn mappings | **n/a — none** | game is unobfuscated; yarn deprecated |

Notes on two of these:

- **Loom `1.17-SNAPSHOT`** is what the official template ships. This matches Fabric's long-standing
  convention of pinning the template to a snapshot line. The 26.2 announcement says to "use Loom 1.17
  and Gradle 9.5.1 (at the time of writing)". `maven-metadata.xml` reports `<latest>1.17-SNAPSHOT</latest>`
  and `<release>1.17.18</release>`. For a reproducible build, pinning `1.17.18` is the safer choice;
  the snapshot floats. (Recommendation is mine; the strings are CONFIRMED.)
- **Fabric API** moves fast — 0.154.1, 0.154.2, 0.155.0, 0.155.2, 0.156.0 all shipped between
  2026-07-06 and 2026-07-28. Re-check https://fabricmc.net/develop before pinning.

---

## 2. `build.gradle`

**CONFIRMED** — verbatim from https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/build.gradle,
cross-checked byte-for-byte against https://cdn.jsdelivr.net/gh/FabricMC/fabric-example-mod@26.2/build.gradle
(the two agreed, which is why I trust the absent `mappings` line rather than assuming the fetch dropped it).

```gradle
plugins {
	id 'net.fabricmc.fabric-loom' version "${loom_version}"
	id 'maven-publish'
}

version = project.mod_version
group = project.maven_group

repositories {
	// Add repositories to retrieve artifacts from in here.
	// You should only use this when depending on other mods because
	// Loom adds the essential maven repositories to download Minecraft and libraries from automatically.
	// See https://docs.gradle.org/current/userguide/declaring_repositories.html
	// for more information about repositories.
}

loom {
	splitEnvironmentSourceSets()

	mods {
		"modid" {
			sourceSet sourceSets.main
			sourceSet sourceSets.client
		}
	}
}

dependencies {
	// To change the versions see the gradle.properties file
	minecraft "com.mojang:minecraft:${project.minecraft_version}"
	implementation "net.fabricmc:fabric-loader:${project.loader_version}"

	// Fabric API. This is technically optional, but you probably want it anyway.
	implementation "net.fabricmc.fabric-api:fabric-api:${project.fabric_api_version}"
}

processResources {
	def version = project.version
	inputs.property "version", version

	filesMatching("fabric.mod.json") {
		expand "version": version
	}
}

tasks.withType(JavaCompile).configureEach {
	it.options.release = 25
}

java {
	// Loom will automatically attach sourcesJar to a RemapSourcesJar task and to the "build" task
	// if it is present.
	// If you remove this line, sources will not be generated.
	withSourcesJar()

	sourceCompatibility = JavaVersion.VERSION_25
	targetCompatibility = JavaVersion.VERSION_25
}

jar {
	def projectName = project.name
	inputs.property "projectName", projectName

	from("LICENSE") {
		rename { "${it}_$projectName"}
	}
}

// configure the maven publication
publishing {
	publications {
		create("mavenJava", MavenPublication) {
			from components.java
		}
	}

	// See https://docs.gradle.org/current/userguide/publishing_maven.html for information on how to set up publishing.
	repositories {
		// Add repositories to publish to here.
		// Notice: This block does NOT have the same function as the block in the top level.
		// The repositories here will be used for publishing your artifact, not for
		// retrieving dependencies.
	}
}
```

Things worth calling out:

- There is **no `mappings` line**. Do not add one.
- `minecraft "com.mojang:minecraft:..."` stays, but `fabric-loader` and `fabric-api` use plain
  `implementation`.
- `splitEnvironmentSourceSets()` is still how the client/main split is enabled, and the `mods { }`
  block still has to register both source sets under the mod id.
- The comment above `withSourcesJar()` still mentions `RemapSourcesJar`; that's stale wording left in
  the upstream template, not a sign that remapping is active.

---

## 3. `settings.gradle`

**CONFIRMED** — https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/settings.gradle

```gradle
pluginManagement {
	repositories {
		maven {
			name = 'Fabric'
			url = 'https://maven.fabricmc.net/'
		}
		mavenCentral()
		gradlePluginPortal()
	}
}

// Should match your modid
rootProject.name = 'modid'
```

---

## 4. `gradle.properties`

**CONFIRMED** — https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradle.properties

```properties
# Done to increase the memory available to gradle.
org.gradle.jvmargs=-Xmx1G
org.gradle.parallel=true

# IntelliJ IDEA is not yet fully compatible with configuration cache, see: https://github.com/FabricMC/fabric-loom/issues/1349
org.gradle.configuration-cache=false

# Fabric Properties
# check these on https://fabricmc.net/develop
minecraft_version=26.2
loader_version=0.19.3
loom_version=1.17-SNAPSHOT

# Mod Properties
mod_version=1.0.0
maven_group=com.example

# Dependencies
fabric_api_version=0.156.0+26.2
```

Note `org.gradle.configuration-cache=false` — the template explicitly disables it because IntelliJ
is not yet fully compatible (upstream issue fabric-loom#1349). Don't "helpfully" turn it on.

## 4b. Gradle wrapper

**CONFIRMED** — https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradle/wrapper/gradle-wrapper.properties

```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-9.5.1-bin.zip
networkTimeout=10000
retries=0
retryBackOffMs=500
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

**Java requirement is a hard floor**: "Minecraft 26.1 requires **Java 25** minimum for the Gradle JVM"
(**CONFIRMED** — https://fabricmc.net/2026/03/14/261.html). This is the Gradle JVM, not just the
compile target — a Gradle daemon on Java 21 will fail.

---

## 5. `fabric.mod.json`

**CONFIRMED** — verbatim from
https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/src/main/resources/fabric.mod.json

```json
{
	"schemaVersion": 1,
	"id": "modid",
	"version": "${version}",
	"name": "Example Mod",
	"description": "This is an example description! Tell everyone what your mod is about!",
	"authors": [
		"Me!"
	],
	"contact": {
		"homepage": "https://fabricmc.net/",
		"sources": "https://github.com/FabricMC/fabric-example-mod"
	},
	"license": "CC0-1.0",
	"icon": "assets/modid/icon.png",
	"environment": "*",
	"entrypoints": {
		"main": [
			"com.example.ExampleMod"
		],
		"client": [
			"com.example.client.ExampleModClient"
		]
	},
	"mixins": [
		"modid.mixins.json",
		{
			"config": "modid.client.mixins.json",
			"environment": "client"
		}
	],
	"depends": {
		"fabricloader": ">=0.19.3",
		"minecraft": "~26.2",
		"java": ">=25",
		"fabric-api": "*"
	}
}
```

- `schemaVersion` is still `1`.
- The client mixin config is wired as an **object** with `"environment": "client"`, while the main
  one is a bare string.
- `"minecraft": "~26.2"` — the tilde range is what the template generates under the new date-based
  scheme.
- `${version}` is substituted by the `processResources` block in `build.gradle`.

---

## 6. Entrypoint interfaces

**CONFIRMED** — the actual source files on the 26.2 branch.

| Entrypoint | Fully-qualified interface | Method |
| --- | --- | --- |
| `main` | `net.fabricmc.api.ModInitializer` | `onInitialize()` |
| `client` | `net.fabricmc.api.ClientModInitializer` | `onInitializeClient()` |

These are Fabric Loader's own classes and were **not** affected by the mappings change — the
`net.fabricmc.api` package is unchanged.

`src/client/java/com/example/client/ExampleModClient.java`:

```java
package com.example.client;

import net.fabricmc.api.ClientModInitializer;

public class ExampleModClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// This entrypoint is suitable for setting up client-specific logic, such as rendering.
	}
}
```

`src/main/java/com/example/ExampleMod.java`:

```java
package com.example;

import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ExampleMod implements ModInitializer {
	public static final String MOD_ID = "modid";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// This code runs as soon as Minecraft is in a mod-load-ready state.
		// However, some things (like resources) may still be uninitialized.
		// Proceed with mild caution.

		LOGGER.info("Hello Fabric world!");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
```

The template now includes an `id(String)` helper by default — note `net.minecraft.resources.Identifier`
and the static factory `Identifier.fromNamespaceAndPath`.

---

## 7. Source layout

**CONFIRMED** — full recursive tree from
https://api.github.com/repos/FabricMC/fabric-example-mod/git/trees/26.2?recursive=1

The split client/main source set layout **is still in use** for 26.2.

```
.
├── .gitattributes
├── .gitignore
├── LICENSE
├── README.md
├── build.gradle
├── settings.gradle
├── gradle.properties
├── gradlew
├── gradlew.bat
├── .github/
│   └── workflows/
│       └── build.yml
├── gradle/
│   └── wrapper/
│       ├── gradle-wrapper.jar
│       └── gradle-wrapper.properties
└── src/
    ├── main/
    │   ├── java/
    │   │   └── com/example/
    │   │       ├── ExampleMod.java
    │   │       └── mixin/
    │   │           └── ExampleMixin.java
    │   └── resources/
    │       ├── fabric.mod.json
    │       ├── modid.mixins.json
    │       └── assets/
    │           └── modid/
    │               └── icon.png
    └── client/
        ├── java/
        │   └── com/example/client/
        │       ├── ExampleModClient.java
        │       └── mixin/
        │           └── ExampleClientMixin.java
        └── resources/
            └── modid.client.mixins.json
```

Per https://docs.fabricmc.net/develop/getting-started/project-structure (**CONFIRMED**):
`src/main/java` is common code (client & server), `src/client/java` is client-exclusive
(rendering, UI logic), and each has its own `resources` tree.

Note there is **no `src/main/resources/data/`** or lang file in the stock template — only the icon.

---

## 8. Mixin configs

**CONFIRMED** — both files verbatim from the 26.2 branch.

`src/main/resources/modid.mixins.json`:

```json
{
	"required": true,
	"package": "com.example.mixin",
	"compatibilityLevel": "JAVA_25",
	"mixins": [
		"ExampleMixin"
	],
	"injectors": {
		"defaultRequire": 1
	},
	"overwrites": {
		"requireAnnotations": true
	}
}
```

`src/client/resources/modid.client.mixins.json`:

```json
{
	"required": true,
	"package": "com.example.client.mixin",
	"compatibilityLevel": "JAVA_25",
	"client": [
		"ExampleClientMixin"
	],
	"injectors": {
		"defaultRequire": 1
	},
	"overwrites": {
		"requireAnnotations": true
	}
}
```

Two differences from older templates: `compatibilityLevel` is now `JAVA_25`, and both configs carry
`"overwrites": { "requireAnnotations": true }`. The client config lists its mixins under the
`"client"` key rather than `"mixins"`.

---

## 9. 26.2-specific gotchas

From https://fabricmc.net/2026/06/15/262.html and https://fabricmc.net/2026/03/14/261.html
(**CONFIRMED** as quoted; the code snippets below are the blog's own examples, not verified by
compiling anything).

Setup-relevant:

- **IntelliJ IDEA 2025.3 or above is required for mixins to work correctly.** Stated in the 26.1
  post; I found no 26.2 statement relaxing it.
- Porting procedure per https://docs.fabricmc.net/develop/porting/: run
  `./gradlew wrapper --gradle-version latest`, bump the versions, then
  `./gradlew --refresh-dependencies`.

Code-level, likely to matter for a GUI mod specifically:

- **GUI reorganization.** Screen management moved off `Minecraft` onto dedicated `Gui` and `Hud`
  classes — `Minecraft.getInstance().gui.setScreen()` replaces `Minecraft.getInstance().setScreen()`.
  This one directly affects a Vault GUI mod.
- **Rendering backend.** 26.2 adds a switchable backend: "26.2 introduces the ability for the backend
  to be changed between the default OpenGL backend and an experimental Vulkan backend, with OpenGL
  planned to be removed once the Vulkan backend is stable." Any raw OpenGL calls must migrate to the
  Blaze3D API or the mod will break.
- **Registration split.** Block and item IDs are now stored separately in `BlockIds`, `BlockItemIds`
  and `ItemIds`; `valueLookupBuilder` must be removed.
- **Fabric API renames** from 26.1 are not backwards compatible — e.g. `ItemGroupEvents` became
  `CreativeModeTabEvents`.

New in Fabric API for 26.2 (may or may not be useful here):

- Enum extension via Fabric Mixin at runtime plus classtweaking at compile time (needs Loader 0.19.0
  and Loom 1.17).
- Tag removal via a `"fabric:remove"` property in tag JSON (Fabric API 0.150.1).
- Experimental Fluid Interaction API (Fabric API 0.150.1).
- Client command attendance: `.requires(FabricClientCommandSource::attended)` (Fabric API 0.152.0).

---

## 10. What I could not confirm

- **Template generator form fields.** https://fabricmc.net/develop/template/ is a client-side app;
  fetching it returns only the page shell, so I could not read the form directly. Per
  https://docs.fabricmc.net/develop/getting-started/creating-a-project (**CONFIRMED**) it asks for
  mod name, package name, and Minecraft version, with advanced options for Kotlin support, Kotlin
  buildscripts, and data generator inclusion. **INFERRED:** there is no mappings selector, since Yarn
  is deprecated and the game is unobfuscated. To confirm, open the page in a real browser.
- **Whether the generator emits `1.17-SNAPSHOT` or a pinned Loom version.** I read the example-mod
  branch, not generator output. To confirm, generate a project and diff its `gradle.properties`.
- **Exact release date of 26.2.** The Fabric post is dated 2026-06-15 but minecraft.wiki says the
  game shipped 2026-06-16. Immaterial for setup.
- **Nothing here was built or run.** No Gradle invocation, no compile, no game launch. Every value is
  read from upstream files. The most likely thing to be wrong is the floating `1.17-SNAPSHOT` Loom
  pin resolving to something that behaves differently than 1.17.18.

---

## Sources

- https://fabricmc.net/2026/06/15/262.html
- https://fabricmc.net/2026/03/14/261.html
- https://docs.fabricmc.net/develop/porting/
- https://docs.fabricmc.net/develop/porting/mappings/
- https://docs.fabricmc.net/develop/loom/
- https://docs.fabricmc.net/develop/getting-started/creating-a-project
- https://docs.fabricmc.net/develop/getting-started/project-structure
- https://github.com/FabricMC/fabric-example-mod (branch `26.2`)
- https://api.modrinth.com/v2/project/fabric-api/version
- https://meta.fabricmc.net/v2/versions/loader/26.2
- https://maven.fabricmc.net/net/fabricmc/fabric-loom/maven-metadata.xml
