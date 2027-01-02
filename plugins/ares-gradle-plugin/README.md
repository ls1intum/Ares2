# Ares Gradle plugin

The Gradle plugin `de.tum.cit.ase.ares`, which sets up Ares 2 for a Postcompile exercise from four settings in `build.gradle`. How instructors use it is described in the documentation page [Protect a Java project: Gradle](../../documentation/docs/instructor/protect-a-java-project/postcompile/gradle.md).

## Build it

The plugin depends on the Ares version in the root `pom.xml`, which may not be released yet. Install Ares into the local Maven repository first, from the repository root, then build the plugin here:

```bash
mvn -B install -DskipTests
cd plugins/ares-gradle-plugin && ./gradlew build
```

`./gradlew build` runs the unit tests and the functional tests, which build small exercises with Gradle TestKit. To run the functional tests on another Gradle version or JDK, as CI does:

```bash
./gradlew functionalTest -PfunctionalTestGradle=8.14.3 -PfunctionalTestJdk=17
```

`./gradlew publishToMavenLocal` puts the plugin and its marker, `de.tum.cit.ase.ares:de.tum.cit.ase.ares.gradle.plugin`, into the local Maven repository, where an exercise finds it through `pluginManagement { repositories { mavenLocal() } }`.
