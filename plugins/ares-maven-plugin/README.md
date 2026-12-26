# Ares Maven plugin

The Maven plugin `de.tum.cit.ase:ares-maven-plugin`, which sets up Ares 2 for a Postcompile exercise from four properties in `pom.xml`. How instructors use it is described in the documentation page [Protect a Java project: Maven](../../documentation/docs/instructor/protect-a-java-project/postcompile/maven.md).

## Build it

The plugin depends on the Ares version in the root `pom.xml`, which may not be released yet. Install Ares into the local Maven repository first, from the repository root, then build the plugin here:

```bash
mvn -B install -DskipTests
cd plugins/ares-maven-plugin && mvn -B verify
```

`mvn verify` runs the unit tests and the integration tests (`*IT`), which build small exercises with a real Maven. Before they run, the build installs the plugin into the local Maven repository, where those exercises find it. The integration tests use the Maven running the build; to use another one, as CI does with Maven 3.9.0:

```bash
mvn -B verify -Dares.it.mavenHome=/path/to/apache-maven-3.9.0
```

`mvn install` puts the plugin into the local Maven repository, where an exercise declaring it finds it.
