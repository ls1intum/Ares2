---
title: "File System Access"
sidebar_position: 4
description: "Which paths the supervised code may read, overwrite, create, execute or delete."
---

:::tip[Simple Story]
A worksheet is a sheet of paper a pupil can be allowed to use. For each worksheet, the rule
sheet says separately whether the pupil can read it, change it, make it, use it or throw it
away.

All five have to be on the rule sheet, even when the answer is no. The teacher does not
accept a rule sheet that leaves one out. A worksheet the rule sheet does not mention is not
allowed.

[Who is who](/instructor/who-is-who)
:::

## Position in the example policy file

The section documented on this page is marked in red. Every page in this section shows the
same example file, so reading them in order walks it from top to bottom.

```yaml title="security-policy.yaml"
thisPolicyFileCompliesToThePolicyVersion: 1
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_WALA_AND_ASPECTJ
  theSupervisedCodeUsesTheFollowingPackage: "org.example"
  theMainClassInsideThisPackageIs: "Main"

  theFollowingClassesAreTestClasses:
    - "org.example.PenguinTest"

  theFollowingResourceAccessesArePermitted:

# policy-focus-start
    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "something.txt"
        readAllFiles: true
        overwriteAllFiles: true
        createAllFiles: true
        executeAllFiles: false
        deleteAllFiles: false
# policy-focus-end

    regardingNetworkConnections:
      - onTheHost: "www.example.com"
        onThePort: 80
        openConnections: true
        sendData: true
        receiveData: true

    regardingCommandExecutions:
      - executeTheCommand: "ls"
        withTheseArguments:
          - "-l"

    regardingThreadCreations:
      - createTheFollowingNumberOfThreads: 10
        ofThisClass: "org.example.Worker"

    regardingPackageImports:
      - importTheFollowingPackage: "java.util"

    regardingTimeouts:
      - timeout: 120000
```

## Fields

Implemented by `FilePermission` in
[`policy/policySubComponents/FilePermission.java`](https://github.com/ls1intum/Ares2/blob/main/src/main/java/de/tum/cit/ase/ares/api/policy/policySubComponents/FilePermission.java).

| Field | Datatype | Explanation | Example | Regex or Range |
| --- | --- | --- | --- | --- |
| `onThisPathAndAllPathsBelow` | `String` | The path this entry governs, and everything beneath it. | `something.txt` | `FILE_PATH_PATTERN`: either `*`, or a non-blank path containing no `*`, no control character and no line or paragraph separator, which must not traverse upwards with `..`. The placeholders `${PROJECT_ROOT}`, `${java.home}`, `${user.home}` and `${java.io.tmpdir}` are recognised; any other `${...}` is rejected. Precompile refuses three more kinds of path: one containing `#` or a carriage return, one with spaces at either end, and a whole bracketed section name such as `[write]`. |
| `readAllFiles` | `boolean` | Permits reading below the path. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `overwriteAllFiles` | `boolean` | Permits replacing the contents of existing files below the path. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `createAllFiles` | `boolean` | Permits creating new files below the path. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `executeAllFiles` | `boolean` | Permits executing files below the path, such as loading a native library. It does not permit a command: that needs an entry under [`regardingCommandExecutions`](/instructor/policy-reference/command-system-access). Once any path permits executing, the program of a permitted command must lie below such a path. | `false` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `deleteAllFiles` | `boolean` | Permits deleting files below the path. | `false` | `true` or `false`. Required: an entry that omits it is rejected on load. |

The placeholders `${java.home}`, `${user.home}` and `${java.io.tmpdir}` take the value each setting had when Ares first read a policy, or a configuration file of its own, in that Java process. Code that changes one of these settings later does not change what an entry covers.

In Precompile, all four placeholders take the value of the machine that generates the files. The generated files hold the finished path, so an entry such as `"${PROJECT_ROOT}/data"` misses its folder when the tests run on another machine or in another folder. Write a path inside the project without a placeholder, such as `"data"`, or generate the files where the tests run.

### What works without an entry

Some file accesses are part of what ordinary Java code does and carry no risk, so Ares allows them even when this list is empty.

| What the student code does | Why it needs no entry |
| --- | --- |
| Draws random numbers with `SecureRandom`, or calls `UUID.randomUUID()` | The Java Development Kit (JDK) reads its random-seed device itself. Opening `/dev/urandom` directly still needs an entry. |
| Uses the system timezone, for example `ZoneId.systemDefault()` or `ZonedDateTime.now()` | The JDK reads the timezone without Java's file classes, so no check sees it. |
| Loads the JDK's trusted certificates, as an encrypted connection does | The certificate file lies inside the Java installation, which is readable anyway. The connection itself still needs a network entry. |
| Formats numbers, dates or text for a locale, or uses a charset | Their data lies inside the Java installation too. |
| Asks for the content type of a file with `Files.probeContentType` | The JDK reads its own table of file types, such as `~/.mime.types`, itself. The file asked about still needs `readAllFiles`. |
| Creates a temporary file without naming a directory: `File.createTempFile(prefix, suffix)` or `Files.createTempFile(prefix, suffix)` | The file always lands in the default temp directory, which Ares fixes when the tests start. |
| Reads or writes through a stream or reader that is not a file, for example `new BufferedReader(new InputStreamReader(System.in))`, a `ByteArrayInputStream`, a `DataInputStream` over a permitted socket, a `ZipInputStream` over memory, or `Properties.load` from a `StringReader` | Only opening a file needs an entry. Ares still refuses a wrapper over a file where the code opens the file. |

A temporary file in a directory the code names still needs an entry for that directory, unless the list has an entry and the directory is exactly the default temp directory. A folder inside the temp directory does not count. `Files.createTempDirectory` always needs an entry with `createAllFiles: true` for the folder it makes the new one in, the default temp directory included.

Ares takes the temp directory from the values the Java Virtual Machine (JVM) started with, so code that changes `java.io.tmpdir` later cannot move it. With instrumentation the Ares agent records them at start-up. With AspectJ no agent is needed, but the test JVM needs the arguments the documented build files pass: `--add-exports java.base/jdk.internal.misc=ALL-UNNAMED`, and, for `File.createTempFile`, `--add-opens java.base/java.io=ALL-UNNAMED`. Without them Ares refuses the temporary file or, with `Files.createTempDirectory`, the temporary folder, and its message names the missing argument.

`java.util.prefs.Preferences` counts as file access, but its backing store has no path to name, so only an entry `"*"` for the action concerned permits it.

An XML parser counts as reading a file, even when the document is in memory: `DocumentBuilder`, `SAXParser` and `XMLReader` need an entry with `readAllFiles: true`. So does every other file the document names, such as a document type or an entity, unless the code hands the parser another source for it. With AspectJ, a document held in a string needs that entry for the project folder, `"${PROJECT_ROOT}"`, or for `"*"`. With instrumentation, Ares refuses an XML catalogue opened with `CatalogManager`, even under an entry for that file. With AspectJ, a catalogue in `javax.xml.catalog.files` needs that entry for `"*"`, because it can lead a parser to any file.

Ares's own files, such as its messages, need no entry either. Ares reads them itself, not on behalf of the student code, so no rule about their names is needed. A file that merely has the same name as one of Ares's files gets the same check as any other.

[The contributor documentation](/contributor/subsystems/aop/baseline-verification) describes how both enforcement backends verify each of these.

### Asking about a file

Some calls do not open a file but ask about it: whether it exists, whether it is a folder, how large it is, when it last changed or who owns it. Ares checks these questions too. A question is allowed on a path at or below any entry of this list, whichever of the five operations that entry permits. An entry that sets all five to `false` permits no question, and an empty list permits none at all. With an empty list the static analysis refuses the `File` calls below before the tests run.

| Class | Calls that ask about a file |
| --- | --- |
| `java.nio.file.Files` | `exists`, `notExists`, `isDirectory`, `isRegularFile`, `isSymbolicLink`, `isReadable`, `isWritable`, `isExecutable`, `isHidden`, `isSameFile`, `size`, `getLastModifiedTime`, `getOwner`, `getPosixFilePermissions`, `readAttributes`, `getAttribute`, `getFileStore`, `readSymbolicLink` |
| `java.nio.file.Path` | `toRealPath` |
| `java.nio.file.spi.FileSystemProvider` | `checkAccess`, `exists`, `readAttributes`, `readAttributesIfExists`, `getFileStore`, `isHidden`, `isSameFile`, `readSymbolicLink` |
| `java.io.File` | `exists`, `isFile`, `isDirectory`, `isHidden`, `length`, `lastModified`, `canRead`, `canWrite`, `canExecute`, `getFreeSpace`, `getTotalSpace`, `getUsableSpace` |
| `javax.swing.filechooser.FileSystemView` | `isRoot`, `isTraversable`, `getSystemDisplayName`, `getSystemTypeDescription`, `getSystemIcon`, `isFileSystem`, `isHiddenFile`, `isFileSystemRoot`, `isDrive`, `isFloppyDrive`, `isComputerNode`, `getParentDirectory`, `isLink`, `getLinkLocation` |

`Files.probeContentType` reads the start of the file, so it needs `readAllFiles`.

Ares follows links before it compares the path, as it does for reading. Ares refuses a link inside a permitted folder that points outside it, even when the call asks not to follow links or the target is missing. A link that points into a permitted folder is allowed, wherever it lies. A question about a file inside an open ZIP archive counts as a question about the archive.

With instrumentation, Ares checks the questions the JDK asks while it carries out a call of the student code as well. `Files.walk` and `Files.find` then leave out an entry whose question Ares refuses, instead of failing. Ares still allows these questions of the JDK:

- `Files.createDirectories` and `File.mkdirs` ask about the folders above a permitted path.
- The JVM looks for a class file or an archive while it loads a class.
- The JDK looks for its own stored list of fonts.
- The JDK searches for a colour profile. Ares checks the file the search finds. It refuses a name with `.` or `..` that only the search folders can resolve.
- A class loader looks up a file on the class path, for example when a library calls `ClassLoader.getResource` or `ResourceBundle.getBundle`. The code learns whether the file is there. Ares refuses opening it unless a file rule names it.

What this check does not cover:

- With AspectJ, Ares checks only the calls in the student code. Information the JDK collects itself and hands back, such as the attributes `Files.walkFileTree` passes to its visitor or the folder contents of `FileSystemView.getFiles`, does not go through this check.
- `File.getCanonicalPath`, `File.getCanonicalFile` and `Path.toUri` do not go through this check.
- `File.toURI` asks whether the path is a folder. With instrumentation, Ares refuses it for a file no rule names. With AspectJ, the call gets its answer.

### Changing the attributes of a file

Changing the time, the owner or the permissions of a file needs `overwriteAllFiles` for it.

The same goes for taking an attribute view with `getFileAttributeView`, from `Files`, a `FileSystemProvider` or a `SecureDirectoryStream`. A view can change the file, and it does not say which file it belongs to, so Ares checks the call that hands it out. Without that permission, Ares refuses code that only reads through a view too. `Files.readAttributes` reads the attributes without a view and counts as [asking about a file](#asking-about-a-file).

A view of a link belongs to the file the link points to, so Ares checks that file. With `LinkOption.NOFOLLOW_LINKS`, the view belongs to the link itself. Ares then checks the place of the link, and the entry for the file it points to does not count.

A `SecureDirectoryStream` needs an absolute path here. Ares refuses a relative path, and the view of the stream's own folder, even with an entry `"*"`, see [Links and opened folders](#links-and-opened-folders).

### What no entry permits

No entry permits reading a class-path resource with `getResourceAsStream`, through a class or a class loader. The class loader chooses the file, so Ares cannot tell which file the call opens.

No entry lets student code change a policy file of the test run through a call Ares checks, even where the entry covers that file, `"*"` included. The exceptions are a test under `@Policy(activated = false)`, which runs without any Ares check, and class-wide code, such as a `@BeforeAll` method, in a class without its own `@Policy`. A policy file of the test run is any file that a `@Policy` annotation names, not only the file of the running test. The annotation counts on a test method, on a test class, and on every class and interface it inherits from. It counts on a nested test class of any of these, at any depth, and on a class around any of these. The parent files that such a policy names under `extendsThePolicyFile` count as well, as do the parents of those. Ares reads a policy file before each test that uses it, so code that rewrites one chooses the rules of a later test, in this test JVM or a later one. Ares therefore refuses writing, creating and deleting a policy file, changing its times or permissions, taking an attribute view of it, and moving, renaming or deleting any folder above it. Reading a policy file stays allowed, and so does creating a folder that already exists. The check follows links and recognises hard links, so Ares refuses writing to a policy file under another name. Ares refuses creating a symbolic link to a policy file or to a folder above one. It recognises a folder above a policy file under a second mount name as well.

Ares follows a stream, a writer or a file channel to the file it writes to, through the streams and writers of the JDK wrapped around it. Ares refuses copying, transferring or storing properties into one that leads to a policy file, whoever opened it. Ares cannot follow a stream, writer or channel class of the student code or of a library to its file. Ares therefore refuses copying, transferring or storing properties into one, or into a stream of the JDK wrapped around one, even where it leads to no file. The same holds for a writer of `Channels.newWriter`, as the JDK hides where it writes to. Use `Files.newBufferedWriter` instead. The standard output and error stay allowed while Ares captures them, but not once the code replaces them with such a class. With `@MirrorOutput`, Ares copies the captured output to the console it found before it first guarded a test, and accepts that console as it is. Ares follows any other stream it copies to, and refuses where that stream leads to a policy file or is such a class. The JDK's streams and writers in memory, such as `ByteArrayOutputStream` and `StringWriter`, stay allowed. A file stream or file channel of the JDK made on a file descriptor rather than a path, such as the input of a process, names no file Ares can check. Ares refuses copying, transferring or storing properties into one, unless it writes to the standard output or error. Ares does not watch plain writes into a stream, so a stream that test code opens on a policy file and hands to the student code is not protected. Never hand student code a stream on a policy file. A log handler (`java.util.logging.FileHandler`) names its files by a pattern rather than a path, and when it starts afresh it renames each older file to the next number. Ares refuses a log handler whose pattern can give the name of a policy file or of a folder above one, counting every number the handler can put in. The allow-list checks its files where they lie, so `%t` and `%h` lead to the temporary and the home folder. While another handler holds the lock on its files, a handler counts its unique number up and writes under new names. The allow-list therefore needs an entry for the folder that holds those names, not only for the first files. Where a symbolic link already stands under one of those names, Ares checks the place the link leads to as well. A log handler made without arguments takes its pattern from the logging setup, which Ares cannot read before the handler exists, so Ares refuses it.

Ares protects the way to a policy file as well. Where the path in `@Policy` passes a link, or a folder that a `..` leaves again, Ares refuses moving, renaming or deleting that link or folder. Otherwise a different policy could appear under the same path while the real file stays untouched. Making a folder on that way that already exists, for example with `Files.createDirectories`, changes nothing and stays allowed. For a policy file that does not exist yet, Ares protects the place where writing to its path creates it, past every link on the way, and those links as well. It protects every missing folder on that way as well, so code cannot create one as a link elsewhere. Many file systems take `policy.yaml` and `Policy.yaml` for one name. While the policy file or folder is missing, Ares therefore refuses creating it in other upper and lower case letters too, on every file system. A file that already exists under such a name and is not the policy file stays allowed.

Ares learns the policy files before the first student code runs. It reads the test plan JUnit hands over in this test JVM and the class of every test that starts. It reads the test classes that the policy of the running test lists under `theFollowingClassesAreTestClasses` as well. A policy file named only by a test class found in none of these places is unknown, and so unprotected. JUnit hands the test plan to a listener that Ares registers itself. A launcher can deactivate that listener, for example with `junit.platform.execution.listeners.deactivate`. Ares then knows only the policy files of the running test class and of the test classes its policy lists. List every test class in the policy, or run all tests in one test JVM and one test plan with that listener, to protect them all. Ares refuses the test before the student code runs where it could not protect one of these policy files. That happens where it cannot read one of these classes, finds a `@Policy` value that is no valid path, or cannot follow the way to the policy file, as in a loop of links. Every test then shows this refusal, and the test at fault can be a hidden one. The refusal therefore names the running test class at most, never the class or file at fault. Run each test class alone to find it.

The protection covers the file-system calls Ares checks, as every file rule does. With AspectJ, Ares sees the call the student code makes, not every file the Java library opens inside such a call. [The contributor documentation](/contributor/subsystems/aop/block-file-system-access) lists the methods Ares checks in each mode. Precompile reads no policy file while the tests run, so it has no such protection and needs none.

### Links and opened folders

Ares judges a path where the file system takes it. A link that points to a file that does not exist yet counts as that file, since writing through the link creates it there. Ares refuses a link it cannot follow, such as a loop of links.

A secure directory stream (`SecureDirectoryStream`) can name a file relative to the folder it opened. Ares refuses such a relative name, as it cannot tell which folder the stream holds without opening internals of the JDK (`sun.nio.fs`) to the student code too. Only a call that reads can use one, and only where the policy allows reading every path. Name the file by its absolute path instead, and Ares checks it like any other path. For the same reason Ares refuses `getFileAttributeView` without a file name, which changes the opened folder itself, even where the policy allows changing that folder. `getFileAttributeView` on such a stream counts as overwriting the file it names, since the view can change the file's times and permissions.

### Names that are no path

Java cannot turn some names into a path, such as a name with a NUL character. On Windows, a name with a second colon is one too. Windows still opens a file under `notes.txt::$DATA`, and that file is `notes.txt` itself. Ares cannot compare such a name with an entry, so it refuses the call in most cases.

- Reading under such a name needs `readAllFiles` for `"*"`, and running it needs `executeAllFiles` for `"*"`. Asking about it needs any entry for `"*"`.
- While Ares protects the policy files, it refuses to write, create or delete under such a name, even with an entry for `"*"`. The name could stand for a policy file. In Precompile, which has no such protection, entries for `"*"` with the matching permissions allow it.
- Ares judges a `file:` URL by the file that the Java library opens for it. The URL can hold a space or a relative name. The rules above hold for a URL that names no file, such as one with a broken `%` code. They hold for a URL that names one file by its parts and another by its text, and for one that the code gave its own `URLStreamHandler`. They hold as well for a `java.net.URI` that Java cannot turn into a path, such as `file:notes.txt`.

Text that names no file, such as the text to write or the name of an attribute, can hold any character. One exception is text that the code gives to the constructor of its own `Writer` class. Ares can refuse it there when it is no valid file name.

## Notes

**Writing a file needs one flag, chosen by whether the file exists.** Opening a file for
writing needs `createAllFiles` when the file does not exist yet and `overwriteAllFiles` when it
does. That holds for every way of writing, from `Files.writeString` and `FileWriter` to
`FileChannel.open` with `CREATE` and `RandomAccessFile` in mode `"rw"`. `createAllFiles` alone therefore lets the code write a new
file with its content, and `overwriteAllFiles` alone lets it replace an existing file but not
make one. An existing file opened with `RandomAccessFile` in mode `"rw"`, `"rws"` or `"rwd"` needs
`readAllFiles` too, since the code can then read what the file holds. `CREATE_NEW` always needs `createAllFiles`, and writing without `CREATE` always needs
`overwriteAllFiles`. A later write through a file that is already open, such as
`FileChannel.write`, needs `overwriteAllFiles`. `createAllFiles` is enough only where the code
created the file through an opening that Ares checked, and only through what that opening
returned. A channel the test class opened still needs `overwriteAllFiles`. With instrumentation,
Ares checks a write or truncate through an open channel only where the code opens the channel and in
transfers, not at each call. Ares refuses a write through a link that points to a missing file,
while a copy or move with `REPLACE_EXISTING` replaces such a link under `overwriteAllFiles`.

**An entry for a ZIP or JAR file covers what is inside.** Code can open an archive with
`FileSystems.newFileSystem(path, env)`, or with a `jar:file:` address in place of the path. It can then
use the usual file methods on the paths in it. Reading inside needs `readAllFiles` for the archive. Any change inside needs `overwriteAllFiles`, and making
a new archive needs `createAllFiles` and `readAllFiles`. Ares refuses the inside of an archive that
the code opened through a link or another archive.
With AspectJ, Ares refuses the inside of an archive opened with a class loader too, while
instrumentation allows it if the Java library itself opened the archive. Opening one by a
`jar:file:` address and with a class loader needs an entry for a network connection as well.
With AspectJ, Ares refuses the inside of every archive while the class path holds a file system
provider from outside the Java library. With AspectJ, the settings of the opening must be a
plain map of the Java library with texts, whole numbers or booleans, such as
`Map.of("create", "true")`.

**The entries cover some Java library methods that open a file by themselves.** Examples are
`KeyStore.getInstance(file, password)`, `MidiSystem.write` and `HttpResponse.BodyHandlers.ofFile`.
Ares checks the file they name: a read needs `readAllFiles`, and a write needs the flag described
above. [The contributor documentation](/contributor/subsystems/aop/block-file-system-access) lists
these methods. `ICC_Profile.getInstance(name)` searches the working folder and the folders of the
system properties `java.iccprofile.path` and `java.class.path`. The entry must cover the file it
finds.

Some of these writes need `createAllFiles` and `overwriteAllFiles` even for a new file. This holds
where code of the caller can run before the library opens the file for the last time. In both modes
it concerns a sound of unknown length, because the library opens its file twice. With
instrumentation such a sound needs `readAllFiles` as well, because the second opening can read.
With AspectJ the rule covers `ClassFile.buildTo` and `ClassFile.buildModuleTo` as well, sounds above
512 MB, and sounds, pieces of music and XML documents whose class is not part of the Java library.
The refusal names this reason.

A text, a character set, a file attribute, a picture or a sound whose class is not part of the Java
library can run its own code before the library opens the file. Until that call ends, the supervised
code cannot make a link there, and cannot move, replace or delete that file or a folder above it, on
any thread. It cannot make a hard link to that file either. Copying the file elsewhere stays allowed.
Where a link is on the way to the file, this holds for every file and folder. A policy
that lets the code read, overwrite and create every file lifts this. Ares cannot stop a change that
had passed its own check when the call began, or one by an external program that the policy allows.
With AspectJ, it cannot stop a change that the Java library makes inside a call, such as the renames
of a log handler.

**Renaming a file needs the same entries as moving it.** `File.renameTo` and `Files.move` need
`readAllFiles` and `deleteAllFiles` for the old place. The new place needs `createAllFiles`, or
`overwriteAllFiles` where a file already is.

**An entry for a folder that does not exist yet covers the way to it.** `File.mkdirs` and
`Files.createDirectories` make the missing folders above a path that `createAllFiles` permits. The
code cannot make one of those folders on its own.

**A log handler needs entries for the folder of its logs.** `java.util.logging.FileHandler` can
give its files further numbers and makes a lock file beside them, so every handler needs
`createAllFiles` for that folder. It needs `overwriteAllFiles` as well where a log exists already, and
where it keeps several files or has a size limit. It needs no `deleteAllFiles` for its own lock file.

**An entry with `executeAllFiles: true` narrows the permitted commands as well.** See
[Command System Access](/instructor/policy-reference/command-system-access).

`createRestrictive(path)` builds an entry that names a path and grants nothing, which is how a deny-all default is expressed for a path that must still be mentioned.

**All six fields are required.** `SecurityPolicySchemaValidator` passes the file field set as both the accepted and the required set, so an entry that leaves a boolean out is rejected when the policy is loaded rather than read as a denial. Write `false` explicitly for every operation the entry does not permit. Omitting the whole entry is what expresses "nothing is permitted here".

The `..` rejection is a security property rather than a convenience: without it a policy entry could name a path inside the project and resolve to one outside it.
