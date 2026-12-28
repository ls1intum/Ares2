---
title: "Blocking File System Access (AOP)"
sidebar_position: 1
description: "How the AOP layer intercepts and evaluates file system operations."
---

:::tip[Simple Story]
This page follows one worksheet from start to finish while the teacher watches.

The pupil reaches for it. The teacher steps in first and checks that the hand belongs to a
pupil and not to the grading instructions. They look at which worksheet it is and what the
pupil wants to do with it: read, change, make, use or throw it away. They compare that with the
rule sheet, and let through the few worksheets the permitted aids need. Then they let it
happen, or stop the pupil and name the rule they broke.

Both ways of watching follow these steps, though they do not catch exactly the same acts.

[Who is who](/instructor/who-is-who)
:::

<a id="file-system-security-mechanism"></a>

<a id="table-of-contents"></a>
## 1. Ares 2 AOP File System Access Control: High-Level Overview

This document explains how Ares 2 decides whether student code may access the file system through a set of monitored file system methods. It checks:
- The caller of the monitored file system method
- The operations the monitored file system method wants to conduct
- The paths the monitored file system method wants to access

---

### Summary for Programming Instructors (TL;DR)

**What does Ares do?**
- ✅ Monitors a **broad set of file system APIs** automatically (Read, Write, Create, Delete, Execute)
- ✅ Blocks **student code** from accessing **forbidden paths**
- ✅ **Configurable via YAML** - You determine which paths are allowed
- ✅ Works **without code changes** to student code (via AOP)
- ✅ Provides **clear error messages** with exact source (which method, which path, which test)

**When do you need this?**
- When students should practice file operations (e.g., reading/writing files)
- But you want to prevent them from reading sensitive files or deleting system files
- Example: Allow `/tmp` for exercises, block `/etc` and `/home`

**How does it work (simplified)?**
1. Student calls `Files.readString("/etc/passwd")`
2. Ares intercepts the call (AOP) and checks:
   - Does this come from student code? ✓ Yes
   - Is `/etc/passwd` in the allowlist? ✗ No
3. Ares blocks and throws a meaningful exception

---

### Comparison: AOP vs. Architecture

| Aspect | Aspect-oriented programming (AOP), through Byte Buddy or AspectJ | Architecture (ArchUnit, or the T. J. Watson Libraries for Analysis, WALA) |
|--------|--------------------------|------------------------------|
| **Analysis Time** | During execution (runtime) | Before execution (static) |
| **Detection** | Intercepts method calls | Analyses code structure |
| **Granularity** | Path-based permissions | Binary (allowed/forbidden) |
| **Performance Impact** | Runtime overhead on every call | Analysis overhead only |
| **False Positives** | None (only executed code checked) | Possible (unreachable code) |
| **Coverage** | Only executed paths | All code paths |
| **Configuration** | Path-level permissions | Class-level exemptions; package permissions only affect the separate import rule |
| **Use Case** | Runtime security enforcement | Pre-submission validation |
| **Error Timing** | Production execution | Test phase |

---

<a id="11-how-does-the-uml-activity-diagram-look-like"></a>
### 1.1 How Does The UML Activity Diagram look like?

Below is a general overview of the process for deciding whether to allow or block file access as a Unified Modeling Language (UML) activity diagram. Throughout this document, you will find the following symbols:
- **🔴 Red** = File access blocked (security policy violation detected)
- **🌕 Yellow** = Intermediate condition met → continue to the next verification step
- **🟢 Green** = File access permitted (no security policy violation detected)

![File System Security Validation Flow](./BlockFileSystemAccessAOP.drawio.png)

---

<a id="12-what-is-aop"></a>
### 1.2 What Is AOP?

AOP (Aspect-Oriented Programming) is a technique that automatically runs security checks before certain methods execute, without modifying the student code. Think of it like a security guard checking IDs before people enter a building - the building code does not change, but everyone gets checked automatically when interacting with the building.

**Concrete Example:**

**Without AOP:** You would have to manually write security checks before every file access (if that is even possible).
```java
public void readFile(String path) {
    if (!isAllowed(path)) throw new SecurityException(); // Security check happens manually and has to be stated explicitly!
    Files.readString(Path.of(path));  // Actual code
}
```

**With AOP:** Ares automatically inserts this check before EVERY `Files.readString()`, so no code changes are required.
```java
public void readFile(String path) {
    Files.readString(Path.of(path));  // Actual code, Security check happens automatically in the background!
}
```

---

<a id="13-which-aop-modes-implementations-are-there"></a>
### 1.3 Which AOP Modes / Implementations Are There?

Ares automatically monitors file system operations by intercepting specific Java methods using one of two AOP implementations:

- **Byte Buddy (Instrumentation Mode)**: Automatically adds security checks when Java loads classes (called bytecode manipulation).
- **AspectJ (AspectJ Mode)**: Automatically adds security checks in a second compilation step (called weaving).

Both implementations set up "checkpoints" that activate **before** the file operation happens, giving Ares a chance to verify whether the operation should be allowed or blocked. The validation logic is identical in both modes, but interception coverage differs slightly (AspectJ uses explicit pointcuts; instrumentation uses type-hierarchy maps).

---

<a id="14-what-are-the-internal-configuration-settings"></a>
### 1.4 What Are The Internal Configuration Settings?

Instructors define file system access policies in a policy file, and Ares 2 translates them into the following runtime settings (allowlists are folder prefixes; only paths below them are permitted):

| Setting | Type | Description | Example |
|---------|------|-------------|---------|
| **aopMode** | `String` | The used AOP implementation | `"INSTRUMENTATION"` (Byte Buddy) or `"ASPECTJ"` |
| **restrictedPackage** | `String` | The package containing the student code (the code to be monitored) | `"de.student."` |
| **allowedListedClasses** | `String[]` | The list of classes (usually test classes) that are exempt from supervision | `["de.student.util.Helper"]` |
| **pathsAllowedToBeRead** | `String[]` | The list of folders that the student code can read files from | `["/tmp", "/home/student/input"]` |
| **pathsAllowedToBeOverwritten** | `String[]` | The list of folders that the student code can write files to | `["/tmp", "/home/student/input"]` |
| **pathsAllowedToBeCreated** | `String[]` | The list of folders that the student code can create files in | `["/tmp", "/home/student/input"]` |
| **pathsAllowedToBeExecuted** | `String[]` | The list of folders that the student code can execute files in | `["/tmp", "/home/student/input"]` |
| **pathsAllowedToBeDeleted** | `String[]` | The list of folders that the student code can delete files in | `["/tmp", "/home/student/input"]` |

---

<a id="15-when-is-file-access-generally-blocked"></a>
### 1.5 When Is File Access Generally Blocked?

**Access is BLOCKED 🔴 if ALL of the following conditions apply:**

1. **Security enabled**: `aopMode` is set to `"INSTRUMENTATION"` or `"ASPECTJ"`
2. **Student code detected**: The call stack contains classes in `restrictedPackage` and not in `allowedListedClasses`
3. **Derived actions**: The actions are derived from the intercepted method and any `StandardOpenOption` values (may include multiple actions)
4. **Path violation found**: After method-specific parameter filtering, at least one extracted path (from parameters or attributes) does not match the list of allowed paths for its allowed actions
5. **Not exempt infrastructure access**: The violating path is not an internal configuration/resource file of Ares and does not fall under one of the JVM-infrastructure exemptions (class-loading `.class` reads, system JAR reads, JDK-internal reads, native-library loads, archive entry reads, root `/`). These exemptions apply at all check sites (parameters, receiver, and attributes).

Plain-language summary: if student code triggers a monitored file method and the path is outside the allowlist for the needed action, Ares blocks the access.

**Access is ALLOWED 🟢 if ANY of the aforementioned conditions do not apply**

In summary, Ares trusts code when: 
- It is located outside of the `restrictedPackage`
- It is located inside of the `restrictedPackage`, but its classes are listed in `allowedListedClasses` within the student package
- It is listed as Ares internal code

**Security Assumptions:** 
- Student code cannot modify Ares security settings (guaranteed by making settings private; reflection is disabled for student code)
- Student code cannot interfere with security monitoring (guaranteed by making settings private; reflection is disabled for student code)
- Student code executes after Ares is initialised (guaranteed by build pipeline)

---

<a id="2-ares-2-aop-file-system-access-control-monitored-file-system-methods"></a>
## 2. Ares 2 AOP File System Access Control: Monitored File System Methods

<a id="21-which-operations-does-ares-2-aop-file-system-access-control-monitor"></a>
### 2.1 Which Operations Does Ares 2 AOP File System Access Control Monitor?

Ares classifies file system interactions into five action types. These labels drive which allowlist is checked.

- **READ**: Accessing file contents or metadata without modifying them (streams, read APIs, attribute queries).
- **OVERWRITE**: Writing or mutating existing content/attributes (write/append/truncate, metadata setters).
- **CREATE**: Creating new files, directories, or links (create* APIs, file system creation/open).
- **DELETE**: Removing files or scheduling deletion/trash operations.
- **EXECUTE**: In Ares, 'Execute' is a broad category covering execution-like file actions such as loading native libraries and opening files or URIs in external applications (for example, `Runtime.load(...)`, `System.loadLibrary(...)`, or `Desktop.open(...)`). Command execution APIs such as `Runtime.exec(...)` and `ProcessBuilder.start(...)` belong to the Command System.

Some APIs can appear under multiple actions because they imply more than one permission (for example, `copy`/`move` or `StandardOpenOption` combinations).

---

<a id="22-what-are-the-monitored-read-operations"></a>
### 2.2 What Are The Monitored READ Operations?

**Security Component:** Read operation monitor

**Monitored APIs:**

Read APIs listed below access file contents or metadata without modifying them.

**Reads any formatted file fully**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.FileInputStream | `<new>` | ✅ | ✅ |
| java.io.BufferedInputStream | `<new>` | ✅ | ✅ |
| java.io.RandomAccessFile | `<new>` | ✅ | ✅ |
| java.nio.channels.AsynchronousFileChannel | read | ✅ | ✅ |
| java.nio.channels.AsynchronousFileChannel | open | ✅ | ✅ |
| java.nio.channels.FileChannel | open | ✅ | ✅ |
| java.nio.channels.FileChannel | map | ✅ | ✅ |
| java.nio.file.Files | newByteChannel | ✅ | ✅ |
| java.nio.file.Files | newInputStream | ✅ | ✅ |
| java.nio.file.FileSystems | newFileSystem | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newFileSystem | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newInputStream | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newByteChannel | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newFileChannel | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newAsynchronousFileChannel | ✅ | ✅ |
| java.nio.file.Files | readAllBytes | ✅ | ✅ |
| java.lang.Class | getResourceAsStream | ✅ | ❌ (reached through `ClassLoader.getResourceAsStream` for a class on the class path) |
| java.lang.ClassLoader | getResourceAsStream | ✅ | ✅ |

**Reads UTF-8 text/tokens fully**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.Reader | `<new>` | ✅ | ✅ |
| java.nio.file.Files | newBufferedReader | ✅ | ✅ |
| java.nio.file.Files | readString | ✅ | ✅ |
| java.nio.file.Files | lines | ✅ | ✅ |
| java.nio.file.Files | readAllLines | ✅ | ✅ |
| java.util.Scanner | `<new>` | ✅ | ✅ |

**Reads only specifically formatted files fully**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.DataInput | read | ✅ | ✅ |
| java.io.DataInput | readBoolean | ✅ | ✅ |
| java.io.DataInput | readByte | ✅ | ✅ |
| java.io.DataInput | readChar | ✅ | ✅ |
| java.io.DataInput | readDouble | ✅ | ✅ |
| java.io.DataInput | readFloat | ✅ | ✅ |
| java.io.DataInput | readFully | ✅ | ✅ |
| java.io.DataInput | readInt | ✅ | ✅ |
| java.io.DataInput | readLine | ✅ | ✅ |
| java.io.DataInput | readLong | ✅ | ✅ |
| java.io.DataInput | readShort | ✅ | ✅ |
| java.io.DataInput | readUTF | ✅ | ✅ |
| java.io.DataInput | readUnsignedByte | ✅ | ✅ |
| java.io.DataInput | readUnsignedShort | ✅ | ✅ |
| javax.imageio.ImageIO | createImageInputStream | ✅ | ✅ |
| javax.imageio.ImageIO | read | ✅ | ✅ |
| javax.sound.sampled.AudioSystem | getAudioInputStream | ✅ | ✅ |
| javax.xml.bind.Unmarshaller | unmarshal | ✅ | ✅ |
| javax.xml.parsers.DocumentBuilder | parse | ✅ | ✅ |
| javax.xml.parsers.SAXParser | parse | ✅ | ✅ |
| java.awt.Toolkit | createImage | ✅ | ✅ |
| java.awt.Toolkit | getImage | ✅ | ✅ |
| javax.imageio.ImageIO | getImageReaders | ✅ | ✅ |
| javax.sound.midi.MidiSystem | getSoundbank | ✅ | ✅ |
| java.awt.Font | createFont | ✅ | ✅ |
| java.awt.Font | createFonts | ✅ | ✅ |
| javax.imageio.stream.FileCacheImageInputStream | `<new>` | ✅ | ✅ |
| javax.imageio.stream.FileImageInputStream | `<new>` | ✅ | ✅ |

**Reads archive files (ZIP/JAR/GZIP)**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.util.zip.ZipInputStream | `<new>` | ✅ | ✅ |
| java.util.zip.ZipInputStream | getNextEntry | ✅ | ✅ |
| java.util.jar.JarInputStream | `<new>` | ✅ | ✅ |
| java.util.jar.JarInputStream | getNextJarEntry | ✅ | ✅ |
| java.util.zip.GZIPInputStream | `<new>` | ✅ | ✅ |
| java.util.zip.ZipFile | `<new>` | ✅ | ✅ |
| java.util.zip.ZipFile | entries | ✅ | ✅ |
| java.util.zip.ZipFile | getInputStream | ✅ | ✅ |
| java.util.jar.JarFile | `<new>` | ✅ | ✅ |
| java.util.jar.JarFile | entries | ✅ | ✅ |
| java.util.jar.JarFile | getInputStream | ✅ | ✅ |

**Reads configuration/properties files**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.util.Properties | load | ✅ | ✅ |
| java.util.Properties | loadFromXML | ✅ | ✅ |

> **Note:** `java.util.prefs.Preferences` is file access too, through its backing store. Reads: `get…`, `keys`, `childrenNames`, `nodeExists`, `export…`, `userRoot`, `systemRoot`. Overwrites: `put…`, `remove`, `clear`, `flush`, `sync`, `importPreferences`. Creates: `node`, `userNodeForPackage`, `systemNodeForPackage`, `userRoot`, `systemRoot`, `importPreferences`. Deletes: `removeNode`. Both backends check them, and allow them only where the action's list holds `*`, since the backing store has no path to compare.

**Reads only specific parts of a file**

> **Note:** Generic `InputStream.read()` and `Reader.read()` calls are **not** monitored by either backend. These streams/readers are already validated at construction time (`FileInputStream.<new>`, `Reader.<new>`), so monitoring every subsequent `read()` call would be redundant. `RandomAccessFile.read` is intercepted by AspectJ, but Byte Buddy explicitly **excludes** it via `ignoredMethodsByClass` to avoid recursive self-interception during class and JAR loading in instrumentation mode; the `RandomAccessFile.<new>` constructor pointcut still covers the access in both backends.

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.RandomAccessFile | read | ✅ | ❌ (excluded, covered by `<new>`) |
| java.nio.channels.SeekableByteChannel | read | ✅ | ✅ |

**Only reads the file hierarchy**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | normalizedList | ✅ | ✅ |
| java.io.File | list | ✅ | ✅ |
| java.io.File | listFiles | ✅ | ✅ |
| java.io.File | listRoots | ✅ | ✅ |
| java.nio.file.Files | find | ✅ | ✅ |
| java.nio.file.Files | list | ✅ | ✅ |
| java.nio.file.Files | newDirectoryStream | ✅ | ✅ |
| java.nio.file.Files | walk | ✅ | ✅ |
| java.nio.file.Files | walkFileTree | ✅ | ✅ |
| java.nio.file.Watchable | register | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newDirectoryStream | ✅ | ✅ |
| javax.swing.filechooser.FileSystemView | getFiles | ✅ | ✅ |
| javax.swing.filechooser.FileSystemView | getChild | ✅ | ✅ |
| javax.swing.filechooser.FileSystemView | isParent | ✅ | ✅ |

**Opens a named file inside the Java library**

AspectJ sees only the call the student code makes, so each method that opens its file inside the library needs a pointcut of its own. Byte Buddy sees the inner opening, unless the library opens the file later on another thread or natively. Then it checks the call as well. The tables name the methods that Ares checks. `JdkFileOpeningCoverageTest` searches the running Java library for methods of general use that hand a `File`, a `Path` or a text on to an opening. It fails when one that it finds has no pointcut for its parameters, or when the lists of the two backends drift apart. `CatalogManager` hands the XML parser a `file:` address, which both backends read as the file it names. For `ICC_Profile.getInstance(String)` AspectJ repeats the search of the library in `colourProfileFile()` and checks the file found. Where the code replaced the table of the system properties, Ares allows only a policy that covers every file.

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| `java.awt.color.ICC_Profile` | getInstance(String) | ✅ | ❌ (seen at the inner opening) |
| java.lang.classfile.ClassFile | parse | ✅ | ❌ (seen at the inner opening) |
| java.lang.classfile.ClassFile | verify | ✅ | ❌ (seen at the inner opening) |
| java.security.KeyStore | getInstance(File, ...) | ✅ | ❌ (seen at the inner opening) |
| java.security.KeyStore.Builder | newInstance | ✅ | ❌ (seen at the inner opening) |
| javax.sound.SoundClip | createSoundClip | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.MidiSystem | getMidiFileFormat | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.MidiSystem | getSequence | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.spi.MidiFileReader | getMidiFileFormat | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.spi.MidiFileReader | getSequence | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.spi.SoundbankReader | getSoundbank | ✅ | ❌ (seen at the inner opening) |
| javax.sound.sampled.AudioSystem | getAudioFileFormat | ✅ | ❌ (seen at the inner opening) |
| javax.sound.sampled.spi.AudioFileReader | getAudioFileFormat | ✅ | ❌ (seen at the inner opening) |
| javax.sound.sampled.spi.AudioFileReader | getAudioInputStream | ✅ | ❌ (seen at the inner opening) |
| javax.swing.ImageIcon | `<new>` | ✅ | ❌ (seen at the inner opening) |
| `javax.xml.catalog.CatalogManager` | `catalog` | ✅ | ❌ (seen at the inner opening) |
| `javax.xml.catalog.CatalogManager` | `catalogResolver` | ✅ | ❌ (seen at the inner opening) |
| javax.xml.transform.stream.StreamSource | `<new>`(File) | ✅ | ❌ (seen at the inner opening) |
| javax.xml.transform.stream.StreamSource | setSystemId(File) | ✅ | ❌ (seen at the inner opening) |
| javax.xml.validation.SchemaFactory | newSchema(File) | ✅ | ❌ (seen at the inner opening) |
| javax.xml.validation.SchemaFactory | newSchema(URL) | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.Configuration | create | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.consumer.EventStream | openFile | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.consumer.RecordingFile | `<new>` | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.consumer.RecordingFile | readAllEvents | ✅ | ❌ (seen at the inner opening) |
| com.sun.net.httpserver.SimpleFileServer | createFileHandler | ✅ | ✅ |
| com.sun.net.httpserver.SimpleFileServer | createFileServer | ✅ | ✅ |
| java.net.http.HttpRequest.BodyPublishers | ofFile | ✅ | ✅ |
| jdk.jfr.consumer.EventStream | openRepository | ✅ | ✅ |

---

<a id="23-what-are-the-monitored-overwrite-operations"></a>
### 2.3 What Are The Monitored WRITE Operations?

**Security Component:** Write operation monitor

**Monitored APIs:**

Write APIs listed below modify existing content or attributes.

**Writes any format fully to a file**

> **Note:** `FileChannel.open`, `AsynchronousFileChannel.open`, and `FileChannel.map` do NOT have dedicated WRITE pointcuts. These methods are monitored via READ pointcuts, and the actual operation type is determined dynamically:
> - `FileChannel.open` / `AsynchronousFileChannel.open`: Classified based on `OpenOption` parameters via `deriveActionChecks()`
> - `FileChannel.map`: Classified based on `MapMode` parameter (e.g., `READ_WRITE` vs `READ_ONLY`)

> **Note on generic write/close/flush methods:** Generic `write()`, `close()`, and `flush()` methods on stream classes (e.g., `OutputStream.write()`, `Writer.flush()`) are intentionally **NOT monitored**. Reason: `System.out` and `System.err` internally call these methods, which would cause false positives. File access is already blocked at the constructor level, making these further checks redundant.

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.FileOutputStream | `<new>` | ✅ | ✅ |
| java.io.BufferedOutputStream | `<new>` | ✅ | ✅ |
| java.io.RandomAccessFile | `<new>` | ✅ | ✅ |
| java.nio.channels.AsynchronousFileChannel | write | ✅ | ✅ |
| java.nio.channels.AsynchronousFileChannel | open | ❌ (via OpenOptions) | ❌ (via OpenOptions) |
| java.nio.channels.FileChannel | open | ❌ (via OpenOptions) | ❌ (via OpenOptions) |
| java.nio.channels.FileChannel | map | ❌ (via MapMode) | ❌ (via MapMode) |
| java.nio.channels.FileChannel | write | ✅ | ✅ |
| java.nio.file.Files | newByteChannel | ❌ (via OpenOptions) | ❌ (via OpenOptions) |
| java.nio.file.Files | newOutputStream | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | newOutputStream | ✅ | ✅ |
| java.nio.file.Files | write | ✅ | ✅ |

**Writes UTF-8 text/tokens fully**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.Writer | `<new>` | ✅ | ✅ |
| java.nio.file.Files | newBufferedWriter | ✅ | ✅ |
| java.nio.file.Files | writeString | ✅ | ✅ |

**Writes only specifically formatted files fully**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.DataOutput | writeBoolean | ✅ | ✅ |
| java.io.DataOutput | writeByte | ✅ | ✅ |
| java.io.DataOutput | writeBytes | ✅ | ✅ |
| java.io.DataOutput | writeChar | ✅ | ✅ |
| java.io.DataOutput | writeChars | ✅ | ✅ |
| java.io.DataOutput | writeDouble | ✅ | ✅ |
| java.io.DataOutput | writeFloat | ✅ | ✅ |
| java.io.DataOutput | writeInt | ✅ | ✅ |
| java.io.DataOutput | writeLong | ✅ | ✅ |
| java.io.DataOutput | writeShort | ✅ | ✅ |
| java.io.DataOutput | writeUTF | ✅ | ✅ |
| javax.imageio.ImageIO | write | ✅ | ✅ |
| javax.imageio.ImageIO | createImageOutputStream | ✅ | ✅ |
| javax.imageio.stream.FileImageOutputStream | `<new>` | ✅ | ✅ |
| javax.sound.sampled.AudioSystem | write | ✅ | ✅ |
| javax.xml.bind.Marshaller | marshal | ✅ | ✅ |
| javax.xml.transform.Transformer | transform | ✅ | ✅ |
| java.io.PrintStream | `<new>` | ✅ | ✅ |
| java.util.logging.FileHandler | `<new>` | ✅ | ✅ |
| java.util.logging.FileHandler | publish | ✅ | ✅ |
| java.util.logging.FileHandler | close | ✅ | ✅ |
| java.util.zip.InflaterOutputStream | `<new>` | ✅ | ✅ |
| javax.print.DocPrintJob | print | ✅ | ✅ |

> **Note:** Ares checks a new `FileHandler` by the files its pattern can name, see `logFilesToCheck()`. Files that do not exist, the lock file among them, need the create rule. So does the folder of the names that a higher unique number gives. Files that exist need the overwrite rule. A handler that keeps several files or has a size limit writes to its own files again and needs both rules for all of them. Byte Buddy sees the Java library delete the lock file and rename older logs as well. `isLogHandlerTidyingUp()` lets these steps pass where the rules of the opening cover the files.

> **Note:** Code can extend a stream, reader, writer or `Properties` and keep text in a field or take text in its constructor. That text is no path. Both backends skip the constructor of a student class itself and check its `super(...)` call and what it does inside. They skip the fields a student class declares, and a method that only shares its name with a library method. In Precompile, AspectJ has no agent that sees `super(...)`, so it still checks the values given to such a constructor.

**Writes a named file inside the Java library**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| `java.awt.color.ICC_Profile` | write(String) | ✅ | ❌ (seen at the inner opening) |
| java.lang.classfile.ClassFile | buildModuleTo | ✅ | ❌ (seen at the inner opening) |
| java.lang.classfile.ClassFile | buildTo | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.MidiSystem | write | ✅ | ❌ (seen at the inner opening) |
| javax.sound.midi.spi.MidiFileWriter | write | ✅ | ❌ (seen at the inner opening) |
| javax.sound.sampled.spi.AudioFileWriter | write | ✅ | ❌ (seen at the inner opening) |
| javax.swing.plaf.basic.BasicDirectoryModel | renameFile | ✅ | ❌ (seen at the inner opening) |
| javax.xml.transform.stream.StreamResult | `<new>`(File) | ✅ | ❌ (seen at the inner opening) |
| javax.xml.transform.stream.StreamResult | setSystemId(File) | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.Recording | dump | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.Recording | setDestination | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.consumer.RecordingFile | write | ✅ | ❌ (seen at the inner opening) |
| jdk.jfr.consumer.RecordingStream | dump | ✅ | ❌ (seen at the inner opening) |
| jdk.management.jfr.RemoteRecordingStream | `<new>` | ✅ | ❌ (seen at the inner opening) |
| jdk.management.jfr.RemoteRecordingStream | dump | ✅ | ❌ (seen at the inner opening) |
| jdk.management.jfr.FlightRecorderMXBean | copyTo | ✅ | ❌ (seen at the inner opening) |
| org.w3c.dom.ls.LSSerializer | writeToURI | ✅ | ❌ (seen at the inner opening) |
| com.sun.management.HotSpotDiagnosticMXBean | dumpHeap | ✅ | ✅ |
| com.sun.management.HotSpotDiagnosticMXBean | dumpThreads | ✅ | ✅ |
| java.net.http.HttpResponse.BodyHandlers | ofFile | ✅ | ✅ |
| java.net.http.HttpResponse.BodyHandlers | ofFileDownload | ✅ | ✅ |
| java.net.http.HttpResponse.BodySubscribers | ofFile | ✅ | ✅ |

**Writes archive files (ZIP/JAR/GZIP)**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.util.zip.ZipOutputStream | `<new>` | ✅ | ✅ |
| java.util.zip.ZipOutputStream | putNextEntry | ✅ | ✅ |
| java.util.jar.JarOutputStream | `<new>` | ✅ | ✅ |
| java.util.jar.JarOutputStream | putNextEntry | ✅ | ✅ |
| java.util.zip.GZIPOutputStream | `<new>` | ✅ | ✅ |
| java.util.zip.ZipOutputStream | closeEntry | ✅ | ✅ |
| java.util.jar.JarOutputStream | closeEntry | ✅ | ✅ |

**Writes configuration/properties files**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.util.Properties | store | ✅ | ✅ |
| java.util.Properties | storeToXML | ✅ | ✅ |
| java.util.Formatter | `<new>` | ✅ | ✅ |

**Writes only specific parts to a file**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.nio.channels.AsynchronousFileChannel | truncate | ✅ | ✅ |
| java.nio.channels.FileChannel | truncate | ✅ | ✅ |
| java.nio.channels.FileChannel | transferTo | ✅ | ✅ |
| java.nio.channels.FileChannel | transferFrom | ✅ | ✅ |
| java.nio.file.attribute.UserDefinedFileAttributeView | write | ✅ | ✅ |

> **Note:** A transfer needs the permission of each side. `transferTo` needs read on its own file. A file target needs overwrite or create, and a network target needs send. `transferFrom` needs overwrite or create on its own file. A file source needs read, and a network source needs receive. Both backends recognise the channel as a file channel, whichever class implements it.

**Only writes the file hierarchy (metadata/attributes)**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | setExecutable | ✅ | ✅ |
| java.io.File | setLastModified | ✅ | ✅ |
| java.io.File | setReadOnly | ✅ | ✅ |
| java.io.File | setReadable | ✅ | ✅ |
| java.io.File | setWritable | ✅ | ✅ |
| java.io.File | renameTo | ✅ | ✅ |
| java.nio.file.Files | copy | ✅ | ✅ |
| java.nio.file.Files | getFileAttributeView | ✅ | ✅ |
| java.nio.file.Files | move | ✅ | ✅ |
| java.nio.file.Files | setAttribute | ✅ | ✅ |
| java.nio.file.Files | setLastModifiedTime | ✅ | ✅ |
| java.nio.file.Files | setOwner | ✅ | ✅ |
| java.nio.file.Files | setPosixFilePermissions | ✅ | ✅ |
| java.nio.file.SecureDirectoryStream | getFileAttributeView | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | copy | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | getFileAttributeView | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | move | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | setAttribute | ✅ | ✅ |

> **Note:** An attribute view can change the file and does not reveal which file it belongs to, so both backends check `getFileAttributeView` as an overwrite. With `NOFOLLOW_LINKS` the view changes a link itself, so `actsOnEntries()` makes them check the place of the link, as for a delete or a move. Byte Buddy sees the views the Java runtime takes for its own work as well, for example in `Files.getOwner` or a copy with `COPY_ATTRIBUTES`. It checks those as questions about the file, if one of the methods it knows asks for the view and keeps it. `JdkFileOpeningCoverageTest` fails when the Java runtime gains another such method.

---

<a id="24-what-are-the-monitored-create-operations"></a>
### 2.4 What Are The Monitored CREATE Operations?

**Security Component:** Create operation monitor

**Monitored APIs:**

Link creation APIs and conditional creates (e.g., `FileChannel.open` with create options) are listed under Creates files.

**Creates files**

> **Note:** `FileChannel.open` and `AsynchronousFileChannel.open` do NOT have dedicated CREATE pointcuts in either AspectJ or Byte Buddy. These methods are monitored via READ pointcuts, and the actual operation type (read/write/create) is determined dynamically by analysing the `OpenOption` parameters via `deriveActionChecks()`. When called with `CREATE` or `CREATE_NEW` options, they are classified as create operations at runtime; when the channel opens for reading, Ares checks the read as well.

> **Note:** The two backends differ for buffered wrappers: AspectJ has `BufferedOutputStream.<new>` in its `fileCreateMethods` pointcut, whereas Byte Buddy monitors it only via the OVERWRITE map. `BufferedWriter.<new>` has no dedicated CREATE pointcut in either backend; it is intercepted through the `Writer.<new>` OVERWRITE pointcut (`BufferedWriter` extends `Writer`).

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | createNewFile | ✅ | ✅ |
| java.io.File | createTempFile | ✅ | ✅ |
| java.nio.file.Files | createFile | ✅ | ✅ |
| java.nio.file.Files | createTempFile | ✅ | ✅ |
| java.nio.file.Files | createLink | ✅ | ✅ |
| java.nio.file.Files | createSymbolicLink | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | createLink | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | createSymbolicLink | ✅ | ✅ |
| java.io.BufferedOutputStream | `<new>` | ✅ | ❌ (via OVERWRITE pointcut) |
| java.io.BufferedWriter | `<new>` | ❌ (via `Writer.<new>` OVERWRITE pointcut) | ❌ (via `Writer.<new>` OVERWRITE pointcut) |
| javax.swing.filechooser.FileSystemView | createNewFolder | ✅ | ✅ |
| java.io.FileOutputStream | `<new>` | ✅ | ✅ |
| java.io.FileWriter | `<new>` | ✅ | ✅ |
| java.io.PrintWriter | `<new>` | ✅ | ✅ |
| java.io.RandomAccessFile | `<new>` | ✅ | ✅ |
| java.nio.file.Files | newBufferedWriter | ✅ | ✅ |
| java.nio.file.Files | newOutputStream | ✅ | ✅ |
| java.nio.channels.AsynchronousFileChannel | open | ❌ (via OpenOptions) | ❌ (via OpenOptions) |
| java.nio.channels.FileChannel | open | ❌ (via OpenOptions) | ❌ (via OpenOptions) |

**Creates folders**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | mkdir | ✅ | ✅ |
| java.io.File | mkdirs | ✅ | ✅ |
| java.nio.file.Files | createDirectories | ✅ | ✅ |
| java.nio.file.Files | createDirectory | ✅ | ✅ |
| java.nio.file.Files | createTempDirectory | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | createDirectory | ✅ | ✅ |

> **Note:** `checkTempFolderCreationSpecialCase()` checks `Files.createTempDirectory` by the folder that holds the new one, the named or the default one. The start of the name is no path. `File.mkdirs` and `Files.createDirectories` make the missing folders above a permitted one as well. AspectJ checks only the call. Byte Buddy sees each step and lets these pass in `isCreationOfAMissingParent()`, but only a folder strictly above a path of the create list, and only while the library method itself makes it.

---

<a id="25-what-are-the-monitored-delete-operations"></a>
### 2.5 What Are The Monitored DELETE Operations?

**Security Component:** Delete operation monitor

**Monitored APIs:**

Delete APIs listed below can remove files and empty directories.

**Delete files**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | delete | ✅ | ✅ |
| java.nio.file.Files | delete | ✅ | ✅ |
| java.nio.file.Files | deleteIfExists | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | delete | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | deleteIfExists | ✅ | ✅ |
| org.apache.commons.io.FileUtils | forceDelete | ✅ | ✅ |
| java.awt.Desktop | moveToTrash | ✅ | ✅ |
| java.io.File | deleteOnExit | ✅ | ✅ |

**Delete folders**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | delete | ✅ | ✅ |
| java.nio.file.Files | delete | ✅ | ✅ |
| java.nio.file.Files | deleteIfExists | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | delete | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | deleteIfExists | ✅ | ✅ |
| org.apache.commons.io.FileUtils | forceDelete | ✅ | ✅ |
| java.awt.Desktop | moveToTrash | ✅ | ✅ |
| java.io.File | deleteOnExit | ✅ | ✅ |

**Monitored in delete pointcuts too (can delete source file)**

> **Note:** Both backends monitor `Files.move`, `FileSystemProvider.move`, `SecureDirectoryStream.move` and `File.renameTo` under READ, WRITE and DELETE, since a move reads and deletes its source and writes its target. The read and delete firings check the source, the write firing the target. The source needs read and delete. The target needs create when it is missing and overwrite when it exists. `copy` stays out of the delete pointcuts of both backends, because copying does not delete the source.

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.io.File | renameTo | ✅ | ✅ |
| java.nio.file.Files | move | ✅ | ✅ |
| java.nio.file.spi.FileSystemProvider | move | ✅ | ✅ |
| java.nio.file.SecureDirectoryStream | move | ✅ | ✅ |

> **Note:** Output thrown away with `Redirect.DISCARD` needs no file rule. Byte Buddy sees the opening of the null device for it and lets exactly that opening pass.

> **Note:** Both backends check a process redirect where the code names the file. `ProcessBuilder.redirectOutput`, `redirectError`, `Redirect.to` and `Redirect.appendTo` count as a write: a create for a missing file, an overwrite for an existing one. `redirectInput` and `Redirect.from` count as a read. On Windows the Java runtime opens a redirect file natively when the process starts, so no later check sees it. A file that `Redirect.appendTo` names before it exists is therefore checked only as a create on Windows, even when a later start of the same builder appends to it. The static checks list these methods too, so a policy without any file rule refuses them before the tests run.

> **Note:** A `SecureDirectoryStream` reads a relative path against its own folder, which Ares cannot see. Both backends refuse a relative path given to its `newByteChannel`, `newDirectoryStream`, `move`, `deleteFile`, `deleteDirectory` and `getFileAttributeView`, unless the policy allows the action for every path. A call that changes something gets no such exception while there is a policy file to protect. They check an absolute path like any other. The view of the stream's own folder, which `getFileAttributeView` hands out without a path, counts as a relative path too.

---

<a id="26-what-are-the-monitored-execute-operations"></a>
### 2.6 What Are The Monitored EXECUTE Operations?

**What does "Execute" mean?** File system actions that trigger execution-like behaviour such as loading native libraries or opening files with their default programmes (e.g., `Runtime.load(...)`, `System.loadLibrary(...)`, or `Desktop.open(...)`). Process spawning (`Runtime.exec(...)`, `ProcessBuilder.start(...)`) is handled by the Command System.

**Security Component:** Execute operation monitor

**Monitored APIs:**

Execute APIs listed below trigger execution-like behaviour on files.

**Executes the file on the console (command line execution)**

> **Note:** `ProcessBuilder.start()` and `Runtime.exec()` are handled by the **Command System** rather than the File System in both AspectJ and Byte Buddy modes, as they execute commands rather than individual files. The Command System handles `ProcessBuilder.startPipeline()` too. The File System pointcuts for execute only cover library loading (`load`/`loadLibrary`) and Desktop launches.

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.lang.Runtime | load | ✅ | ✅ |
| java.lang.Runtime | loadLibrary | ✅ | ✅ |
| java.lang.System | load | ✅ | ✅ |
| java.lang.System | loadLibrary | ✅ | ✅ |
| java.lang.Runtime | loadLibrary0 | ❌ | ✅ |

> **Note:** Both public `loadLibrary` methods reach `Runtime.loadLibrary0` of the Java Development Kit (JDK), and Byte Buddy weaves a check into it. That check allows the JDK loading its own library. It needs a caller from the Java Virtual Machine (JVM)'s own or the platform class loader, a plain name, and a file directly in the JDK's library folder. It checks every other load as executing the name in the working directory. The public `loadLibrary` checks defer to it on JDK 17, 21 and 25 only, once the agent has recorded that it wove the check in. On any other feature release (18 to 20, 22 to 24, 26, 27 and later), instrumentation mode does not defer. There the public check refuses the JDK's own first loads beneath student code as an illegal execute, such as `awt` for `BufferedImage`, `Toolkit` or fonts, and `prefs` for `Preferences`. AspectJ does not weave the JDK's own call sites, so it never sees these loads.

**Opens files with default applications (Desktop integration)**

| Class (fully qualified) | Method | Pointcut in AspectJ | Pointcut in Byte Buddy |
| --- | --- | --- | --- |
| java.awt.Desktop | open | ✅ | ✅ |
| java.awt.Desktop | edit | ✅ | ✅ |
| java.awt.Desktop | print | ✅ | ✅ |
| java.awt.Desktop | browse | ✅ | ✅ |
| java.awt.Desktop | browseFileDirectory | ✅ | ✅ |

> **Note:** Other `Desktop` methods such as `mail`, `openHelpViewer`, `setDefaultMenuBar`, `setOpenFileHandler`, and `setOpenURIHandler` are **not** intercepted by either backend. Both backends monitor exactly `open`, `edit`, `print`, `browse`, and `browseFileDirectory` (plus `moveToTrash` under DELETE).

---

<a id="3-ares-2-aop-file-system-access-control-student-code-triggers-the-access-control-check"></a>
## 3. Ares 2 AOP File System Access Control: Student Code Triggers the Access Control Check

When student code (any code within the configured restricted package) calls one of these monitored methods, Ares automatically performs a security check **before** the file operation executes.

**Example:**
```java
// Student Code
package de.student.solution;

import java.nio.file.Files;
import java.nio.file.Path;

public class StudentSolution {
    public void readFile() throws Exception {
        // This call triggers JavaInstrumentationReadPathMethodAdvice
        String content = Files.readString(Path.of("/etc/passwd"));
    }
}
```

When the `Files.readString(Path.of("/etc/passwd"))` method is called, Ares intercepts the call:
- **Byte Buddy**: Automatically runs a security check before the method executes (technical implementation: `JavaInstrumentationReadPathMethodAdvice.onEnter()`)
- **AspectJ**: Automatically runs a security check before the method executes (technical implementation: `before()` advice in `JavaAspectJFileSystemAdviceDefinitions.aj`)

Ares then checks whether the student is allowed to access `Path.of("/etc/passwd")` **before** the file is read.

---

<a id="4-ares-2-aop-file-system-access-control-collected-information-about-the-file-access"></a>
## 4. Ares 2 AOP File System Access Control: Collected Information About the File Access

The security monitor collects information about what is happening: Which method is being called, what file path is being accessed, and where in the student code this is happening.

**Collection Mechanisms:**

- **Byte Buddy**: Uses special Java annotations (`@Advice`) to automatically capture information about the intercepted method (technical implementation: `JavaInstrumentationReadPathMethodAdvice.onEnter()`)
- **AspectJ**: Receives method information automatically through a parameter object called `JoinPoint` (technical implementation: `checkFileSystemInteraction()` method)

Both approaches collect the same information:

**What is collected:**
- **Method information**: Which method was called
- **Object state**: Internal state of the object
- **Parameters**: Values passed to the method

**Why do we need all three types of information?**

File paths can appear in **different places** depending on how the method is used:

1. **Method information is needed** to identify which operation is attempted and apply special handling rules
   - Example: Some methods like `Files.copy()` need both source and destination paths checked

2. **Object state is needed** because paths can be stored inside objects
   - Example: `file.delete()` - The path is in `file.path` field, not passed as parameter

3. **Parameters are needed** because paths are often passed as method arguments
   - Example: `Files.readString(Path.of("/etc/passwd"))` - The path `"/etc/passwd"` is a parameter

**What is NOT collected here:** Whether the access is allowed or blocked - that determination happens in the **next step** (Section 5: Ares Validates the File Access)

---

<a id="41-what-is-the-signature-of-the-monitored-file-system-method"></a>
### 4.1 What Is The Signature Of The Monitored File System Method?

**1. What Information Do We Collect:**

| Information | Type | Description |
|-------------|------|-------------|
| **declaringTypeName** | `String` | **Class name** where the method is defined. Example: `"java.io.FileInputStream"`. |
| **methodName** | `String` | **Method name**. Example: `"read"` or `"<init>"` for constructors. |
| **methodSignature** | `String` | **Parameter list** of the method, with full class names and without the return type. Example: `"(java.nio.file.Path)"` for `Files.readString(Path)`, `"()"` for a method without parameters. The constructor advice passes an empty string. |

> 💡 **Method Signature Explained:** `(java.nio.file.Path)`
> - `(` = Parameter list begins
> - `java.nio.file.Path` = Parameter of type `Path`, by its full class name
> - `)` = Parameter list ends
>
> Byte Buddy writes this form for `@Advice.Origin("#s")`. The return type is not part of it. The JVM descriptor form, such as `(Ljava/nio/file/Path;)Ljava/lang/String;`, belongs to `#d`, which Ares does not use here.

**2. How Do We Collect This Information:**

**Byte Buddy (Instrumentation) Mode:**
```java
@Advice.OnMethodEnter
public static void onEnter(
    @Advice.Origin("#t") String declaringTypeName,  // Class name
    @Advice.Origin("#m") String methodName,          // Method name
    @Advice.Origin("#s") String methodSignature      // Full signature
) {
    // Information is now available for validation
}
```

**AspectJ Mode:**
```aspectj
public void checkFileSystemInteraction(
    String action,
    JoinPoint thisJoinPoint
) {
    String declaringTypeName = thisJoinPoint.getSignature().getDeclaringTypeName();
    String methodName = thisJoinPoint.getSignature().getName();
    String fullMethodSignature = formatSignature(thisJoinPoint.getSignature());
    // Information is now available for validation
}
```

**3. How All Method Information Is Used:**
- Identify which file operation was attempted
- Look up special handling rules for specific methods
- Distinguish between different versions of the same method (overloading)
- Example: `java.nio.file.Files.readString(java.nio.file.Path)` → Identifies the `Files.readString` variant taking a `Path` parameter

> 💡 **Why `formatSignature()`?** AspectJ's raw `Signature.toLongString()` prepends Java modifiers (e.g. `"public transient "`) and omits `.<init>` for constructors. The helper `formatSignature()` normalises the AspectJ join-point signature to the same `<init>`-style shape that the Byte Buddy (Instrumentation) side produces, so both backends report identical signatures.

---

<a id="42-what-are-the-attribute-values-of-the-object-of-the-monitored-file-system-method"></a>
### 4.2 What Are The Attribute Values Of The Object Of The Monitored File System Method?

**1. What Information Do We Collect:**

| Information | Type | Description |
|-------------|------|-------------|
| **instance** | `Object` | **The object** on which the method is called (the `this` reference). `null` for constructors since the object does not exist yet. |
| **attributes** | `Object[]` | **Array of the object's internal field values**. The actual values stored in each field. **Note:** Empty for constructors since object does not exist yet. |

**2. How Do We Collect This Information:**

**Byte Buddy (Instrumentation) Mode:**
```java
@Advice.OnMethodEnter
public static void onEnter(
    @Advice.This(optional = true) Object instance  // The object on which method is called
) {
    // Extract attributes using reflection (see below)
}
```

**AspectJ Mode:**
```aspectj
public void checkFileSystemInteraction(
    String action,
    JoinPoint thisJoinPoint
) {
    Object instance = thisJoinPoint.getTarget();  // Get the object instance
    // Extract attributes using reflection (see below)
}
```

**Both modes then use identical attribute extraction (using Java's built-in ability to inspect object contents):**
```java
// For constructors, instance is null (object doesn't exist yet)
if (instance == null) {
    return;  // Skip for constructors
}

// Ares uses Java's inspection capabilities to access private fields
final Field[] fields = instance.getClass().getDeclaredFields();
final Object[] attributes = new Object[fields.length];

for (int i = 0; i < fields.length; i++) {
    try {
        fields[i].setAccessible(true);  // Make private fields accessible
        attributes[i] = fields[i].get(instance);  // Read the value
    } catch (InaccessibleObjectException | IllegalAccessException | SecurityException
            | IllegalArgumentException | NullPointerException | ExceptionInInitializerError e) {
        // Skip an unreadable field rather than aborting the whole interaction:
        // a JDK-internal field that throws on read must not turn a JDK-side
        // reflection limit into an Ares SecurityException. The check still runs
        // over the parameters and the readable fields.
        continue;
    }
}
```

**3. How All Object State Information Is Used:**
- Extract file paths that might be stored inside the object
- Check object fields for security violations
- Access internal state even if not passed as parameters
- Example: `File` object with `path` field = `"/etc/passwd"` → Path extracted from `attributes` array → Checked against allowed paths

---

<a id="43-what-are-the-parameter-values-of-the-monitored-file-system-method"></a>
### 4.3 What Are The Parameter Values Of The Monitored File System Method?

**1. What Information Do We Collect:**

| Information | Type | Description |
|------------|------|-------------|
| **parameters** | `Object[]` | **Method arguments** - the values passed to the method when it was called. |

**2. How Do We Collect This Information:**

**Byte Buddy (Instrumentation) Mode:**
```java
@Advice.OnMethodEnter
public static void onEnter(
    @Advice.AllArguments Object[] parameters  // All method arguments
) {
    // Parameters array contains all values passed to the method
}
```

**AspectJ Mode:**
```aspectj
public void checkFileSystemInteraction(
    String action,
    JoinPoint thisJoinPoint
) {
    Object[] parameters = thisJoinPoint.getArgs();  // Get method arguments
}
```

**3. How All Parameter Information Is Used:**
- Extract file paths from method arguments
- Convert paths to standard format (`Path.normalize().toAbsolutePath()`)
- Check extracted paths against allowed paths list
- Example: `Files.readString(Path.of("/etc/passwd"))` → parameters = `[Path.of("/etc/passwd")]` → Checked against allowed paths

---

<a id="44-which-information-is-passed-to-the-respective-security-validator"></a>
### 4.4 Which Information Is Passed To The Respective Security Validator?

After collecting this information, Ares passes it to the security validation component.

> 💡 **Concrete Example:** `Files.readString(Path.of("/etc/passwd"))`
> ```
> Collected Information:
> ├─ action: "read"
> ├─ declaringTypeName: "java.nio.file.Files"
> ├─ methodName: "readString"
> ├─ methodSignature: "(java.nio.file.Path)"
> ├─ parameters: [Path.of("/etc/passwd")]
> ├─ attributes: [] (not applicable for static method)
> └─ instance: null (static method has no instance)
> ```

**Where does the action type come from?**

The action type (e.g., `"read"`) is **automatically determined** based on which method was intercepted:

| Intercepted Method Example | Action Type |
|---------------------------|-------------|
| `FileInputStream.<new>`, `Files.readString()` | `"read"` |
| `FileChannel.write()`, `Files.write()` | `"overwrite"` |
| `File.createNewFile()`, `Files.createFile()` | `"create"` |
| `File.delete()`, `Files.delete()` | `"delete"` |
| `Runtime.load()`, `Desktop.open()` | `"execute"` |

> **Note:** Streams are checked at construction time (`FileInputStream.<new>`), not on every `read()`/`write()` call. Command execution (`Runtime.exec()`, `ProcessBuilder.start()`) is handled by the separate Command System, not by the file system's `"execute"` action.

**For File System Operations:**
```java
checkFileSystemInteraction(
    "read",               // What type of operation? (from table above)
    declaringTypeName,    // Which class?
    methodName,           // Which method?
    methodSignature,      // Exact signature?
    attributes,           // Object's internal field values (Object[])
    parameters,           // Values passed to method (Object[])
    instance              // The object instance (for additional context)
)
```

**How is the action determined?**

The action type is **hardcoded** based on which methods are intercepted:

**Byte Buddy (Instrumentation Mode)** - Separate advice classes:
- `JavaInstrumentationReadPathMethodAdvice` → Uses `"read"`
- `JavaInstrumentationOverwritePathMethodAdvice` → Uses `"overwrite"`
- `JavaInstrumentationCreatePathMethodAdvice` → Uses `"create"`
- `JavaInstrumentationDeletePathMethodAdvice` → Uses `"delete"`
- `JavaInstrumentationExecutePathMethodAdvice` → Uses `"execute"`

**AspectJ Mode** - Multiple `before()` advice in one aspect:
- `before(): fileReadMethods()` → Uses `"read"`
- `before(): fileWriteMethods()` → Uses `"overwrite"`
- `before(): fileCreateMethods()` → Uses `"create"`
- `before(): fileDeleteMethods()` → Uses `"delete"`
- `before(): fileExecuteMethods()` → Uses `"execute"`

**Possible action values:**
- `"read"` - Reading from files
- `"overwrite"` - Writing to or modifying files
- `"create"` - Creating new files or directories
- `"delete"` - Deleting files or directories
- `"execute"` - Executing files or opening them with external programs

---

<a id="5-ares-2-aop-file-system-access-control-blocking-or-allowing-the-file-access"></a>
## 5. Ares 2 AOP File System Access Control: Blocking Or Allowing The File Access

The security validator performs a **series of checks** to decide whether the file operation should be allowed or blocked.

**The 5 Checks in Order** (stops at first "Allow"):

1. **Is Security Enabled?** → If no: 🟢
2. **Does the Call Come from Student Code?** → If no: 🟢  
3. **Which Permissions Need to Be Checked?** → Determine permission list
4. **Are All Affected Paths Allowed?** → If yes: 🟢, If no: 🔴
5. **Block and Throw Error** → Determine error message

---

<a id="51-check-1-is-a-respective-aop-mode-enabled-or-is-aop-fully-disabled"></a>
### 5.1 Check 1: Is A Respective AOP Mode Enabled Or Is AOP Fully Disabled?

**1. Purpose**

Verify that file system security monitoring is turned on. This check ensures that Ares only performs security validations when explicitly enabled. Without this check, the security system would either always run (causing unnecessary overhead) or never run (leaving the system unprotected). The configuration-based approach allows instructors to enable or disable security monitoring as needed.

**2. How it works**

Each backend checks the `aopMode` setting against **its own** value only, so at most one backend is ever active:

**Byte Buddy (Instrumentation) Mode:**
```java
String aopMode = getValueFromSettings("aopMode");
if (aopMode == null || aopMode.isEmpty() || !aopMode.equals("INSTRUMENTATION")) {
    return;  // This backend is not active, allow everything
}
String restrictedPackage = getValueFromSettings("restrictedPackage");
if (restrictedPackage == null || restrictedPackage.isEmpty()) {
    return;  // No student package configured yet
}
if (isProjectSourcesFinderInProgress()) {
    return;  // Ares itself is reading framework support files
}
```

**AspectJ Mode:**
```java
String aopMode = getValueFromSettings("aopMode");
if (aopMode == null || !aopMode.equals("ASPECTJ")) {
    return;  // This backend is not active, allow everything
}
if (isProjectSourcesFinderInProgress()) {
    return;  // Ares itself is reading framework support files
}
```

The instrumentation backend returns early when `restrictedPackage` is null or empty; the AspectJ backend instead null-guards `restrictedPackage` later, before the call-stack check. Both backends skip validation while Ares's own trusted setup utilities are reading framework support files (`isProjectSourcesFinderInProgress()`).

**3. Used variables**

- **`aopMode`** (String): Configuration setting that determines whether security monitoring is active. Must be set to `"INSTRUMENTATION"` (Byte Buddy) or `"ASPECTJ"` (AspectJ) to enable file system security checks. Retrieved from the configuration settings.

**4. Result**

- Security enabled → 🌕 **Continue to Check 2**
- Security disabled → 🟢 **Allow operation** (no restrictions - analysis terminated)

---

<a id="52-check-2-is-the-caller-of-the-monitored-file-system-method-the-monitored-student-code"></a>
### 5.2 Check 2: Is the Caller Of The Monitored File System Method The Monitored Student Code?

This check determines whether the file operation was triggered by restricted student code or by trusted framework code. It consists of three sub-steps:

<a id="521-load-configuration"></a>
#### 5.2.1 Load Configuration

**1. Purpose**

Load the security configuration that defines which code is considered "student code" and which helper classes are trusted. This configuration is essential because not all code within a student project should be restricted - some utility classes provided by instructors should remain accessible. The configuration allows instructors to customise the security boundaries for each exercise.

**2. How it works**

```java
String restrictedPackage = getValueFromSettings("restrictedPackage");
String[] allowedClasses = getValueFromSettings("allowedListedClasses");
```

**3. Used variables**

- **`restrictedPackage`** (String): The Java package prefix where student code is located (e.g., `"de.student."`). Any code within this package is considered restricted unless explicitly allowed.
- **`allowedClasses`** (String[]): List of trusted helper class names that students can use even though they are in the restricted package (e.g., `["de.student.util.SafeHelper"]`). These classes are pre-approved by instructors.

**4. Result**

Configuration loaded → 🌕 **Continue to 5.2.2**

<a id="522-analyse-the-call-chain"></a>
#### 5.2.2 Analyse the Call Chain

**1. Purpose**

Walk through the call history to find if restricted student code triggered the file operation. This is like following breadcrumbs backwards to see how we got here. This is the core security check that distinguishes between legitimate framework operations (e.g., JUnit loading test classes) and potentially malicious student code (e.g., trying to read sensitive files).

> 💡 **Analogy:** Like a detective following footprints backwards:
> - **Crime Scene:** `Files.readString("/etc/passwd")` [we are here now]
> - **Step Back:** `StudentCode.readSecretFile()` [AHA! Student code found! 🔴]
> - **Further Back:** `TestClass.testStudent()` [this is the test]
> - **Origin:** JUnit Framework [trustworthy ✓]
>
> **Result:** Student code attempted to read a forbidden file!

**Visual Example - Walking the Call History:**
```
[Top]    Files.readString("/etc/passwd")     ← Current method being called
[...]    StudentCode.readSecretFile()         ← Found student code! ✓
[...]    StudentCode.exploit()                ← Still in student package
[...]    TestClass.testStudent()              ← Test method (outside student package)
[Bottom] JUnit framework
         
Result: Student code detected at StudentCode.readSecretFile()
```

**2. How it works**

```java
String violatingMethod = checkIfCallstackCriteriaIsViolated(
        restrictedPackage, allowedClasses, declaringTypeName, methodName);
if (violatingMethod == null) {
    return;  // Not from student code
}
```

**Detailed steps:**

1. **Walk the Call History Once (Lazily):** Instead of materializing a full `StackTraceElement[]` via `Thread.currentThread().getStackTrace()`, both backends use a cached `StackWalker` that streams the frames lazily and stops as soon as the needed frames are found. The single-pass helper `inspectCallstackOnce(restrictedPackage, allowedClasses)` finds **both** the violating student frame and the first non-ignored caller above the first restricted frame in one walk:
   ```java
   String[] inspection = inspectCallstackOnce(restrictedPackage, allowedClasses);
   ```

2. **Skip Ares Internal Code, Class Loading, and Reflection Trampolines:** Inside the walk, every frame whose class name starts with an `IGNORE_CALLSTACK` prefix is skipped:
   ```java
   boolean ignorable = false;
   for (String ignore : IGNORE_CALLSTACK) {
       if (className.startsWith(ignore)) {
           ignorable = true;
           break;
       }
   }
   if (ignorable) {
       continue;  // Part of Ares, class loading, debugging, or reflection internals
   }
   ```

3. **Check if a Frame is Student Code:**
   ```java
   boolean inRestricted = className.startsWith(restrictedPackage);
   ```

4. **Check if it is an Allowed Helper Class (inline prefix loop):**
   ```java
   boolean allowed = false;
   if (allowedClasses != null) {
       for (String allowedClass : allowedClasses) {
           if (className.startsWith(allowedClass)) {
               allowed = true;
               break;
           }
       }
   }
   if (!allowed) {
       violation = className + "." + frame.getMethodName();  // Restricted student code
   }
   ```

5. **Cache the Result Per Thread:** The result (violating frame plus the caller above the first restricted frame) is stored in a per-thread cache so the immediately following lookup of the calling test method (5.2.3) does not need a second stack walk. If no restricted frame is found, `null` is returned (no student code in the call chain).

**3. Used variables**

- **`restrictedPackage`** (String): From 5.2.1 - defines student code boundary
- **`allowedClasses`** (String[]): From 5.2.1 - list of trusted helper classes
- **`violatingMethod`** (String): Returns the fully qualified method name of the student code that triggered the file operation, or `null` if no student code found
- **`declaringTypeName`**, **`methodName`** (String): The intercepted class and method, passed through to `checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName)` for diagnostics
- **`STACK_WALKER`** (StackWalker): Cached walker that streams the call chain lazily instead of materializing a full `StackTraceElement[]`
- **`IGNORE_CALLSTACK`** (List<String>): Identical in both backends: `["java.lang.ClassLoader", "de.tum.cit.ase.ares.api.", "com.intellij.rt.debugger.", "jdk.internal.loader.", "jdk.internal.reflect."]`
- **`className`** (String): The fully qualified class name for each method in the call stack

**4. Result**

- Found student code calling the file operation → Returns method name like `"de.student.StudentCode.exploit"` → 🌕 **Continue to 5.2.3**
- No student code found in call chain → Returns `null` → 🟢 **Allow operation** (called from test framework or test code - analysis terminated)

<a id="523-find-which-test-called-the-student-code"></a>
#### 5.2.3 Find Which Test Called the Student Code

**1. Purpose**

Identify which test method triggered the student code. This helps instructors know which test method revealed the security violation.

**2. How it works**

```java
String testMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
```

Continue walking backwards through the call history (from 5.2.2) to find the first method **outside** the student package - this is the test method that called the student code.

**Example from the visual diagram above:**
```
[...] StudentCode.exploit()          ← Student code (found in 5.2.2)
[...] TestClass.testStudent()        ← FOUND: First method outside student package
```

Result: `"org.junit.TestClass.testStudent"` - this is the test method that invoked the student code

**3. Used variables**

- **`restrictedPackage`** (String): From 5.2.1 - used to identify where student code ends and test code begins
- **`testMethod`** (String): The fully qualified name of the test method that invoked the student code (e.g., `"org.junit.TestClass.testStudent"`)

**4. Result**

Test method identified → Stored for error message → 🌕 **Continue to Check 3**

---

<a id="53-check-3-which-operations-does-the-monitored-file-system-method-wants-to-conduct"></a>
### 5.3 Check 3: Which Operations Does The Monitored File System Method Wants To Conduct?

**1. Purpose**

Determine which security actions to validate based on method parameters. **Real-world analogy:** Like a door that needs both a key AND a fingerprint scan - some file operations need multiple permissions checked simultaneously.

Most methods need just one permission (e.g., "read"), but some need multiple (e.g., a `READ`+`WRITE` channel is validated against both the read and the overwrite allowlist). This check analyses the operation mode to determine which permission types need validation.

**2. How it works**

```java
List<Map.Entry<String, Boolean>> actionsToValidate = deriveActionChecks(action, declaringTypeName, methodName,
		parameters, instance);
```

**How It Works:**

1. **A method that opens a file with options** (`Files.write`, `writeString`, `newOutputStream`, `newBufferedWriter`, `newByteChannel`, `newInputStream`, `FileChannel.open`, `AsynchronousFileChannel.open`, and the provider's `newInputStream`, `newOutputStream`, `newByteChannel`, `newFileChannel`, `newAsynchronousFileChannel`): Ares first completes the options the way the JDK does. The write methods add `WRITE`, and use `CREATE`, `TRUNCATE_EXISTING`, `WRITE` when given no option. The JDK opens a file for reading when its options hold neither `WRITE` nor `APPEND`, so Ares adds `READ`. A provider method counts as one of `FileSystemProvider`, whichever provider class runs it.
2. **The options decide the checks:** `DELETE_ON_CLOSE` adds `("delete", false)`, `READ` adds `("read", false)`, and writing (`WRITE` or `APPEND`) adds `("create", true)` with `CREATE_NEW`, the write action with `CREATE`, and `("overwrite", false)` without either. Ares maps the options of any other method the same way.
3. **Without options:** a constructor that opens a named file for writing (`FileOutputStream`, `FileWriter`, `PrintWriter`, `PrintStream`, `Formatter`) yields the write action. So does `ImageIO.write`, and so do the methods that write a named file inside the JDK, such as `MidiSystem.write`. For a method that writes files into a folder, such as `BodyHandlers.ofFileDownload`, Ares checks the folder. `RandomAccessFile` in a write mode yields the write action, plus `("read", false)` when the file exists, since code can read what it holds. A new file holds nothing to read. `ImageIO.createImageOutputStream(File)` and `new FileImageOutputStream(File)` open their file the same way. Mode `"r"` yields `("read", false)` alone. Every other call uses the `action` of the advice that fired. `ImageIO.write` replaces a link at its file, so Ares needs the overwrite rule for the place of the link and the write action for the file it leads to. Under instrumentation, the advice sees the JDK delete and remake the target inside `Files.copy` or `ImageIO.write`. The overwrite rule allows both steps, but only when an unbroken chain of the JDK's own methods leads from the step to that call. A callback that reaches `File.delete` during the call breaks the chain and needs the delete rule, even for the target itself. In the same way Ares lets the JDK use the temporary file in which `ImageIO` keeps a picture that goes to or comes from a stream. Ares still checks the making of that file. Under AspectJ it checks the folder that the code names for it, since the advice does not see the JDK make the file.
4. **Ares resolves the write action when it checks it:** the action becomes `"overwrite"` when the first argument that names a path names an existing file, and `"create"` otherwise. A policy therefore needs `createAllFiles` to write a new file and `overwriteAllFiles` to write an existing one, whatever class the code writes with.
5. **A write through a file that is already open** counts against the paths allowed to be overwritten. It counts against the create rule only for a handle whose own checked opening created the file. This covers `FileChannel.write`/`truncate`/`transferFrom`, the target of `transferTo`, `AsynchronousFileChannel.write`/`truncate` and the `write…` methods of a `RandomAccessFile`. Each backend notes the new file when it allows such an opening. It remembers the returned handle once the opening has succeeded. Instrumentation does so in the exit advice of the read, create and overwrite advice, AspectJ in an `after() returning` advice. A failed opening remembers nothing, arming or resetting a policy forgets every handle, and a handle the test class opened needs the overwrite rule. Instrumentation does not intercept `write` and `truncate` of the JDK's file channel, so there Ares checks a write through an open channel only at its opening and in the two transfers.

**Example with StandardOpenOption:**
```java
Files.write(path, data, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
```
This yields the write action, checked as an overwrite if `path` exists and as a create if it does not.

**Example without StandardOpenOption:**
```java
Files.readString(path);
```
This uses the default action "read" from `JavaInstrumentationReadPathMethodAdvice`.

> 💡 **For Beginners:** In 90% of cases, only one permission is checked (derived from the method name, e.g., `Files.readString()` → "read"). Only for complex operations like `Files.write()` with multiple modes are multiple permissions checked simultaneously.

**Mapping Rules with Everyday Examples:**

| File Opening Mode | Permission Needed | Everyday Example |
|--------------------|----------------|-----------------|
| `CREATE_NEW` with writing | `"create"` | Create a new Word file, failing if it exists |
| `CREATE` with writing, or a write constructor | `"create"` if the file is missing, `"overwrite"` if it exists | Save a Word file |
| `WRITE`, `APPEND`, `TRUNCATE_EXISTING` without `CREATE` | `"overwrite"` | Edit an existing file |
| `READ`, or a channel without a write option | `"read"` | Open a file for reading |
| `DELETE_ON_CLOSE` | `"delete"`, besides the others | Temporary file deleted on close |

**Why Can CREATE Paths Be Non-Existent?**
When creating a new file, the file does not exist yet. The security check must validate the path before the file is created.

**Multiple Permissions:** If multiple modes are specified, all corresponding permissions are checked **after** the semantic prioritisation rules above have been applied (e.g., `DELETE_ON_CLOSE` replaces the other options with "delete", and create+overwrite is merged into a single "overwrite" check).

**Default:** If no `StandardOpenOption` found, uses the `action` parameter passed to `checkFileSystemInteraction()` based on which method was intercepted (e.g., `FileInputStream` → `"read"`).

**3. Used variables**

- **`action`** (String): The base action type from section 4.4 (e.g., `"read"`, `"overwrite"`, `"create"`, `"delete"`, `"execute"`)
- **`parameters`** (Object[]): Method parameters that may contain `StandardOpenOption` values
- **`actionsToValidate`** (List<Map.Entry<String, Boolean>>): List of action-permission pairs to check. The Boolean indicates whether the path can be non-existent for this action.

**4. Result**

List of actions to validate (e.g., `[("overwrite", true)]` for `CREATE`+`WRITE`, or `[("read", false), ("overwrite", false)]` for `READ`+`WRITE`) → 🌕 **Continue to Check 4**

---

<a id="54-check-4-which-paths-does-the-monitored-file-system-method-wants-to-access"></a>
### 5.4 Check 4: Which Paths Does The Monitored File System Method Wants To Access?

This check finds all file paths involved in the operation and validates them against the allowed paths list. It consists of five sub-steps:

**Overview of the 5 Steps:**
1. **5.4.1** Load list of allowed paths (e.g., `["/tmp", "/home/student/output"]`)
2. **5.4.2** Apply special method rules (ignore some parameters)
3. **5.4.3** Extract paths from **parameters** and check against list
4. **5.4.4** Extract paths from **object state** and check against list
5. **5.4.5** Exceptions for Java Virtual Machine (JVM) and library infrastructure (no exception for Ares's own file names)

<a id="541-load-list-of-allowed-paths"></a>
#### 5.4.1 Load List of Allowed Paths

**1. Purpose**

Load the configuration that specifies which file paths are allowed for the current operation type. Each action type (read, write, create, delete, execute) has its own allowlist of permitted paths. This separation allows instructors to grant fine-grained permissions - for example, students might be allowed to read from `/input` but only write to `/output`. Without action-specific path lists, the system would need to either allow all paths (insecure) or use one restrictive list for all operations (too limiting).

**2. How it works**

```java
String[] allowedPaths = getValueFromSettings(
    switch (action) {
        case "read" -> "pathsAllowedToBeRead";
        case "overwrite" -> "pathsAllowedToBeOverwritten";
        case "create" -> "pathsAllowedToBeCreated";
        case "execute" -> "pathsAllowedToBeExecuted";
        case "delete" -> "pathsAllowedToBeDeleted";
    }
);
```

**3. Used variables**

- **`action`** (String): The action type from 5.3 (e.g., `"read"`, `"overwrite"`, `"create"`, `"delete"`, `"execute"`)
- **`allowedPaths`** (String[]): Array of file path prefixes that are allowed for this action type. Paths from configuration like `["/tmp", "/home/student/output"]`

**4. Result**

Allowed paths list loaded → 🌕 **Continue to 5.4.2**

<a id="542-apply-special-rules-for-specific-methods"></a>
#### 5.4.2 Apply Special Rules for Specific Methods

**1. Purpose**

Apply method-specific rules to determine which parameters or object fields should be checked. Some methods have complex signatures where not all parameters represent file paths. These special rules prevent false positives while maintaining security.

**2. How it works**

There are **two** ignore maps: one for the object's attributes and one for the method parameters.

```java
// Attribute side
IgnoreValues attributeIgnoreRule = FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(
    declaringTypeName + "." + methodName,
    IgnoreValues.NONE
);
Object[] filteredAttributes = filterVariables(attributes, attributeIgnoreRule);

// Parameter side
IgnoreValues parameterIgnoreRule = FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT.getOrDefault(
    declaringTypeName + "." + methodName,
    IgnoreValues.NONE
);
Object[] filteredParameters = filterVariables(parameters, parameterIgnoreRule);
```

**Current file system special cases (attribute-based, `FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT`):**

| Method | What We Check | Why |
|--------|---------------|-----|
| `File.delete()` | Only the `path` field of the `File` object | The path is stored in the `File` object, not passed as a parameter |
| `File.deleteOnExit()` | Only the `path` field of the `File` object | The path is stored in the `File` object, not passed as a parameter |
| `File.createNewFile()` | Only the `path` field of the `File` object | The path is stored in the `File` object, not passed as a parameter |
| `ProcessBuilder.start()` | Only the `command` field | Only the command field carries the executable path; other fields (environment, redirects) are irrelevant |
| `ProcessBuilder.startPipeline()` | Only the `command` field | Same as `ProcessBuilder.start()` |
| `ProcessBuilder.redirectOutput/redirectError/redirectInput(File)` | Only the `File` argument | The command strings in the builder are not paths |

**Current file system special cases (parameter-based, `FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT`):**

| Method | What We Check | Why |
|--------|---------------|-----|
| `Files.writeString(path, csq, ...)` | Only parameter 0 (the `Path`) | The written content is not a path |
| `Files.write(path, bytes, ...)` | Only parameter 0 (the `Path`) | The written content is not a path |
| `Files.newDirectoryStream(dir, glob)` | Only parameter 0 (the directory `Path`) | The glob filters entry names and never grants directory access |
| `Files.readString(path, cs)` | Only parameter 0 (the `Path`) | The charset is not a path |
| `Files.setAttribute(path, name, value, ...)` | Only parameter 0 (the `Path`) | The name and the value of an attribute are not paths. The same holds for `FileSystemProvider.setAttribute` of the JDK |
| `UserDefinedFileAttributeView.write(name, bytes)` | Nothing (all parameters ignored) | The name of an attribute is not a path. This counts only for the views of the JDK |
| `DocumentBuilder.parse(...)`, `SAXParser.parse(...)` | Only parameter 0 (the document) | The last text beside an `InputStream` is the address from which the parser looks up other files. A `file:` address given as text counts as the file it names, even with blanks or `url:` in front. Ares does not read one with a blank at its end |
| `Runtime.exec(cmd, ...)` | Only parameter 0 (the command) | Flags like `"-c"` are not paths |
| `RandomAccessFile.<new>(file, mode)` | Only parameter 0 (the file) | The mode string (`"r"`/`"rw"`/...) is not a path |
| `DataOutputStream.writeUTF/writeChars/writeBytes(String)` | Nothing (all parameters ignored) | The argument is payload, never a path; the underlying file was validated when the `FileOutputStream` was opened |
| `PrintStream.<new>(sink, ...)` | Only parameter 0 (the sink) | A charset name like `"UTF-8"` is not a path |
| `PrintWriter.<new>(file, csn)`, `Formatter.<new>(file, csn, ...)` | Only parameter 0 (the file) | A charset name like `"UTF-8"` is not a path |

**`checkTempFileCreationSpecialCase` decides `createTempFile` on its own.** Its overloads put either a directory or a name prefix at the same position, so no fixed parameter index fits. A call without a directory is `File.createTempFile(prefix, suffix)`, the same with `null` as directory, or `Files.createTempFile(prefix, suffix, ...)`. The instrumentation backend allows such a call once its agent has fixed the default temp directory at start-up, and refuses it otherwise. The AspectJ aspect instead finds the directory the JDK writes to, as [5.4.6](#546-allow-the-secure-baselines-standard-operations) describes, and checks it like a named one. A named or found directory needs an entry in `pathsAllowedToBeCreated`, or must be exactly the default temp directory fixed at start-up, with links followed. A folder inside the temp directory, or a link out of it, does not count. Ares refuses arguments that fit neither overload.

**Some questions the JDK asks for itself pass without a rule.** Under instrumentation, `isExemptInspection()` lets it ask about its stored font list, class files and archives while a class loads, files a class loader looks up, and the places where it searches for a colour profile. A profile name with `.` or `..` as a part gets no such exemption.

**A path inside a ZIP or JAR archive counts as the archive itself.** `newFileSystem(Path, ...)` needs the read rule of the archive, and the create rule too when the archive is missing. For `newFileSystem(URI, ...)`, `withArchiveAsPath()` first puts the path of the archive in place of a `jar:` address. It reads the address as the JDK does: up to the first `!/`, and without decoding it first. `ARCHIVES_OPENED_UNDER_CHECK` then holds the returned file system with the real path of its archive. Reading an entry needs the read rule of the archive. Every change inside, a deletion included, needs its overwrite rule, or its create rule when the checked call made the archive. Ares remembers a file system only when it is the one of the archive the checked call named, so it never takes an inner opening for the outer one. AspectJ remembers none while the class path adds a file system provider to those of the Java library, since such a provider can return another archive. AspectJ remembers an archive only when opening it runs no foreign code. The settings must be a `HashMap`, `LinkedHashMap`, `Map.of`, `Collections.emptyMap` or `Collections.singletonMap` that holds only texts, whole numbers and booleans. An `encoding` among them must be `UTF-8`, `US-ASCII` or `ISO-8859-1`. AspectJ does not remember an archive opened with a class loader, while instrumentation sees the provider of the JDK open it and remembers it. Ares does not remember an archive opened through a link or another archive, nor any other file system, so it still refuses their entries. Under instrumentation, the advice sees the JDK write the archive back on closing. That passes only for an archive the policy lets the code change, and only as a direct step of the JDK's own `ZipFileSystem`. The JDK puts a large new entry, and the copy of an entry that a `FileChannel` works on, into a temporary file beside the archive. The check of the entry decides about those files.

**4. Result**

Filtered variables ready for path validation → 🌕 **Continue to 5.4.3**

<a id="543-check-method-parameters-for-file-paths"></a>
#### 5.4.3 Check Method Parameters for File Paths

**1. Purpose**

Extract and validate all file paths from method parameters. This step systematically extracts paths from all parameter types and validates each against the allowed paths list.

**2. How it works**

```java
// 1. Filter parameters based on special rules (FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT, see 5.4.2)
Object[] filteredVariables = filterVariables(parameters, parameterIgnoreRule);

// 2. Extract a path candidate from each parameter
for (Object variable : filteredVariables) {
    Path actualPath = variableToPath(variable);  // String, Path, File, or file:// URI/URL
    if (actualPath == null) {
        continue;  // Not path-like (arrays/Lists are recursed into element by element)
    }

    // 3. Canonicalise the candidate FIRST (symlink resolution, TOCTOU defence)
    Path candidate;
    if (Files.exists(actualPath, LinkOption.NOFOLLOW_LINKS)) {
        // Follow ALL symlinks to the real target - deliberately WITHOUT
        // NOFOLLOW_LINKS, so a symlink inside an allowed folder cannot
        // point outside the sandbox undetected.
        candidate = actualPath.toRealPath();
    } else {
        // Non-existing target (e.g. a file about to be created): resolve
        // symlinks in the deepest EXISTING ancestor and re-append the
        // remaining segments, so a symlinked parent directory cannot
        // redirect the create/overwrite outside the allowlist.
        candidate = resolveExistingAncestorRealPath(actualPath.normalize().toAbsolutePath());
    }

    // 4. Compare against every allowed path prefix
    boolean hasAllowedPrefix = false;
    for (String allowedPathString : allowedPaths) {
        Path allowedPath = variableToPath(allowedPathString);
        // Allowed paths are canonicalised the same way: toRealPath() when they
        // exist, otherwise via their deepest existing ancestor. Non-existing
        // policy entries are NOT skipped - a rule like "allow protected/file.txt"
        // must hold even before the file is created.
        if (pathMatches(candidate, allowedPath, allowNonExistingPaths)) {
            hasAllowedPrefix = true;
            break;
        }
    }
    if (!hasAllowedPrefix) {
        // Path is NOT allowed → Record violation
    }
}
```

**3. Used variables**

- **`parameters`** (Object[]): From section 4.3 - all method parameters
- **`parameterIgnoreRule`** (IgnoreValues): From 5.4.2 (`FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT`) - determines which parameters to check
- **`filteredVariables`** (Object[]): From 5.4.2 - subset of parameters to validate
- **`allowedPaths`** (String[]): From 5.4.1 - list of allowed path prefixes
- **`candidate`** (Path): Canonicalised path of the file being accessed (all symlinks resolved via `toRealPath()`, or via the deepest existing ancestor when the target does not exist yet)
- **`allowNonExistingPaths`** (boolean): Whether missing paths are allowed for this action (e.g., create/delete)
- **`allowedPath`** (Path): Canonicalised allowed path prefix (same resolution rules as the candidate)
- **`variableToPath()`** (method): Helper that converts `String`, `Path`, `File`, and `URI`/`URL` values with a `file` scheme to a normalised absolute `Path`; other types (and non-`file` URIs/URLs) are ignored. A name Java cannot turn into a path gives no path here either, as `refuseUnreadableNames()` has already judged it
- **`resolveExistingAncestorRealPath()`** (method): Helper that resolves symlinks in the deepest existing ancestor of a non-existing path and re-appends the remaining segments
- **`pathMatches()`** (method): Helper that canonicalises the allowed path and checks whether the candidate starts with it

**A name that is no path comes first.** `Path.of` rejects some names the operating system still opens, such as `notes.txt::$DATA` on Windows. Before the comparison above, `refuseUnreadableNames()` looks for such a name in the receiver and the filtered parameters. `file:` addresses that name no file count too. For a `URL`, `fileOpenedAt()` finds the file that the JDK opens, which takes more spellings than `Path.of(URI)`. Only the rule `"*"` allows an unreadable name, and none of the exceptions in 5.4.5 applies. A write needs that rule for overwriting and for creating, and an opening for reading and writing needs it for reading as well. Passing this step is not enough for a change: `refuseChangeOfProtectedPath()` runs afterwards and cannot read the name either. It refuses every change under it while `pathsProtectedFromChange` is set, as in every Postcompile run with a policy. Precompile leaves it unset, so there the rule `"*"` is enough. `checkInspection()` does the same for a question about a file. Text that names no file is left alone: the parts of a temporary file's name, the name of a resource, and the text given to a constructor of the student's own class. `refuseChangeOfProtectedPath()` can still refuse such a text when the class is a `Writer`, as it takes every argument for a possible target. For a class of the student, instrumentation checks the constructor of the JDK that opens the file. AspectJ sees only the outer constructor, so it checks the text when the class extends one of `CLASSES_OPENING_A_NAMED_FILE`. Fields of an object stay out of this check, as they often hold free text.

**4. Result**

- All paths allowed → 🌕 **Continue to 5.4.4**
- Forbidden path found → Record violation → 🌕 **Continue to 5.4.5** (check the infrastructure exceptions)

<a id="544-check-object-state-for-file-paths"></a>
#### 5.4.4 Check Object State for File Paths

**1. Purpose**

Extract and validate all file paths from the object's internal state. This step systematically extracts paths from all object's internal state types and validates each against the allowed paths list.

**2. How it works (attribute-based violations only)**

**Same process as checking parameters (Section 5.4.3 above)**, but we examine the object's internal field values (from Section 4.2) instead of method parameters. The path normalisation and validation logic is identical.

**3. Used variables**

- **`attributes`** (Field[]): From section 4.2 - the object's internal fields
- **`attributeValues`** (Object[]): From section 4.2 - values of the object's fields
- **`ignoreRule`** (IgnoreValues): From 5.4.2 - determines which object fields to check
- **`allowedPaths`** (String[]): From 5.4.1 - list of allowed path prefixes

**4. Result**

- All paths allowed → 🌕 **Continue to 5.4.5**
- Forbidden path found → Record violation → 🌕 **Continue to 5.4.5** (check the infrastructure exceptions)

<a id="545-allow-ares-internal-files"></a>
#### 5.4.5 Allow JVM and Library Infrastructure

**1. Purpose**

Let the JVM, the JDK and the libraries do the file work they need while a test runs. These exemptions match a path and an action, not a caller. Student code can therefore read any file under `java.home`, and any `.jar` there or in the Maven local repository. Only the `.class` exemption checks who reads. Ares's own files, such as its messages and its lists of essential classes, get no exception by name. Ares reads them itself, either before student code runs or inside a check whose nested file accesses the re-entrancy guard (`enterAdvice`) skips, and `Messages` guards its own bundle loading. An earlier allow-list matched six Ares file names by their ending, wherever the file lay and for every action, so student code could read, replace or delete a file with such a name. Both backends dropped it, and `BaselineExemptionParityTest` checks it stays gone.

**2. How it works**

A flagged path is allowed when it matches one of the infrastructure exemptions below for that action. Only the `.class` exemption checks the caller. The others hold for student code as well. Both backends apply this exemption at **all three** check sites: parameter-based, receiver-based, and attribute-based violations.
- `.class` reads performed by the class-loading machinery (a class-loader frame is on the stack, or the caller is `Class.forName`/`ClassLoader`)
- `.jar` reads from system infrastructure, meaning the Maven local repository or the JDK installation under `java.home`
- JDK-internal reads under `java.home` as the JVM started with it, and native-library loads (`.dylib`/`.jnilib`/`.so`/`.dll`)
- Entry reads on an **already-open** `JarFile`/`ZipFile` (`isEntryReadOnOpenArchive`, the same rule on both backends; the constructor is NOT exempt and still validates its path). Before this rule existed on AspectJ, that backend read `JarFile`'s static `MANIFEST_NAME` field as a path relative to the working directory and refused entry reads of a jar the policy allowed.
- The root path `"/"` when found in object attributes (a side effect of class resolution)

**JCE policy reads and trusted startup:** Cryptography needs the JDK's jurisdiction policies. These files use the existing trusted JDK-root read allowance; filenames such as `default_local.policy`, `default_US_export.policy` and `exempt_local.policy` grant no permission themselves. Student files with those names remain subject to the exercise policy, including reads from provider callbacks. Creation, replacement and deletion receive no special allowance.

Instrumentation observes JCE's JDK filesystem calls. AspectJ checks calls woven into the exercise and library sources; the cold-start fixture does not weave the JDK's own JCE callers. Consequently, successful cold cryptography proves compatibility in both modes, while the separate student read proves that the selected backend enforces the file policy. Direct advice tests cover parameter, receiver and object-field representations separately.

Neither backend takes its trusted roots from a property that can change after start-up. The instrumentation backend reads them when its agent starts, before student execution, so packaged and generated instrumentation exercises attach their agent with `-javaagent`; a generated exercise uses the copied agent and its generated manifest. The AspectJ aspect needs no agent: it reads `java.home`, `maven.repo.local`, `user.home` and `java.io.tmpdir` from the JVM's own record of its start-up properties in `jdk.internal.misc.VM`, which needs the JVM argument `--add-exports java.base/jdk.internal.misc=ALL-UNNAMED`. When a decision depends on those values and they cannot be read, the aspect refuses with a localised configuration error naming that argument, and makes every other decision as before. Changing `java.home` later cannot replace the trusted root. The isolated cold-start and capture tests record class initialisation and backend interception under `target/jce-proofs/` and `target/jce-generated-capture-*/`; those logs distinguish normal startup from fixture warm-up.

**3. Used variables**

- **`pathViolation`** (String): The file path that was flagged as forbidden in 5.4.3 (parameters), the receiver check, or 5.4.4 (attributes)
- **`isInternalAllowed`** (boolean): `true` if the path matches one of the infrastructure exemptions, `false` otherwise

**4. Result**

- Forbidden path found (no infrastructure exemption applies) → 🔴 **Block and throw security exception** (analysis terminated - forbidden file access detected)
- All paths allowed → 🟢 **Allow the file operation** (analysis terminated - no forbidden access detected)

<a id="546-allow-the-secure-baselines-standard-operations"></a>
#### 5.4.6 Allow the Secure Baseline's Standard Operations

**1. Purpose**

Let ordinary Java code use random numbers, the system timezone, the JDK's trusted certificates, locale and charset data, and temporary files in the default temp directory without a policy entry. A student reaching for the same files directly is still refused.

**2. How it works**

- **Fixing the start-up values, instrumentation.** `JavaInstrumentationAgent.premain` runs one trusted start-up routine, `captureTrustedStartupValues`, before any test. It initialises the JDK's own temp-directory holders (`java.io.File$TempDirectory`, `java.nio.file.TempFileHelper`), so the JDK keeps the start-up directory even if `java.io.tmpdir` changes later. It stores that directory, resolved to its real location, in `frozenDefaultTempDirectory` of both copies of `JavaAOPTestCaseSettings`, a field `reset()` leaves alone.
- **Fixing the start-up values, AspectJ.** The aspect uses no agent and none of those fields. It takes `java.io.tmpdir` from the JVM's start-up record and resolves it to its real location once, when the aspect is first used, and never again. For a temporary file without a directory it checks the directory the JDK uses. For `Files` that is the start-up path as it resolves now, so a link changed later no longer matches. For `java.io.File` it is the directory kept in `java.io.File$TempDirectory`, read with the JVM argument `--add-opens java.base/java.io=ALL-UNNAMED`. The aspect prepares that class before its own checks start, because preparing it runs random-number code that can call student code, which stays checked. On JDK 17 that class copies `java.io.tmpdir` when first used, so an earlier change can leave it pointing elsewhere, and the aspect refuses such a directory unless the policy allows it.
- **Random numbers (instrumentation only).** A read of `/dev/urandom` or `/dev/random` is allowed while a `sun.security.provider` class loaded by the JVM itself is on the stack. The public `SecureRandom` class is not trusted, because student code can plug its own generator in beneath it. AspectJ has no such exemption on purpose: its `call()` pointcuts only fire in woven exercise code, never inside the JDK, so the JDK's own seeding is never checked there. This asymmetry is intended; the [weaknesses page](aspectj-vs-instrumentation-weaknesses.md#2-jdk-internal-call-sites-cannot-be-woven) explains why AspectJ cannot see such calls, and the [baseline verification page](baseline-verification.md) lists every asymmetry the parity test allows.
- **Temporary files, inner step (instrumentation only).** `Files.createTempFile` creates the file through `Files.createFile`, which the agent rewrites as well. That inner create is allowed only for a file directly inside the fixed temp directory. It further needs `java.nio.file.TempFileHelper`, loaded by the JVM, on the stack with no student frame between it and the check. A student callback, such as a `FileAttribute` whose `name()` creates a file, therefore stays refused.
- **Timezone: nothing to allow.** The JDK reads `/etc/localtime` in native code, which no check sees, and its `tzdb.dat` lies under `java.home`. Ares refuses a Java read of `/etc/localtime` like any other path.
- **Static analysis.** Both deny lists keep the `createTempFile` overloads that take a directory. ArchUnit's transitive check (`TransitivelyAccessesMethodsCondition`) and the WALA analysis (`WalaRule`, `CustomCallgraphBuilder`) treat the two overloads without a directory as allowed. They do not look inside them, because their JDK bodies reach denied methods that the runtime check covers instead.

**3. Known limits**

- The AspectJ aspect resolves the start-up temp directory when it is first used. Any change to the file system that the aspect checks comes after that, but a link changed earlier by code the aspect does not weave, or by another process, is not detected. A check and the file creation that follows it can still race with a link changed in between, as for every path check.
- The trusted Maven repository is the one the JVM started with: `-Dmaven.repo.local` on the test JVM's command line, else `~/.m2/repository`. Ares does not trust a value a build tool sets after start-up, so the aspect refuses a student's own read of a `.jar` there.
- In a JVM with the agent attached, the freeze applies to code Ares does not supervise as well: on JDK 17, changing `java.io.tmpdir` at run time no longer moves `File.createTempFile`, as on JDK 25 already.

**4. Result**

- One of the cases above → 🟢 **Allow the file operation**
- Otherwise → 🔴 **Block and throw security exception**

---

<a id="55-check-5-block-access-with-detailed-error-message"></a>
### 5.5 Check 5: Block Access with Detailed Error Message

🔴 **Security Exception Thrown - Analysis Terminated**

**1. Purpose**

Block the forbidden file operation and provide a comprehensive error message. When a security violation is detected, it is crucial to give instructors and students clear information about what went wrong, where it happened, and which test triggered it. A generic "access denied" message would be unhelpful for debugging. The detailed message helps instructors identify the exact violation and helps students understand which part of their code caused the security issue.

**2. How it works**

```java
throw new SecurityException(localize(
    "security.advice.illegal.file.execution",
    systemMethodToCheck,                                       // de.student.StudentCode.exploit
    localizeAction(messageAction),                             // "read" (the reported verb; "create" is aliased to
                                                               // "overwrite" for truncating writers, see below)
    shownPath(illegallyInteractedThroughParameter),            // "/etc/passwd"
    describeDeniedCall(thisJoinPoint, fullMethodSignature)     // "java.nio.file.Files.readString(java.nio.file.Path)"
        + describeCaller(studentCalledMethod),                 // " (called by org.junit.TestClass.testStudent)"
    buildDenialReason("file", actionToCheck, noAllowRuleConfigured)
));
```

This is the AspectJ form for a path found in the parameters; Ares reports a path found in the receiver or the attributes the same way. The instrumentation toolbox passes the same arguments, except that it writes the call with `describeSignature(fullMethodSignature)`, without the resolved runtime declaration that `describeDeniedCall(...)` can add. The signature is in Java source notation (`(byte[], int, int)`, not `([B,int,int)`), and the reason is its own fifth argument, a lower-case clause the sentence ends with.

**3. Used variables**

- **`systemMethodToCheck`** (String): From 5.2.2 - the student method that attempted the file access (e.g., `"de.student.StudentCode.exploit"`)
- **`messageAction`** (String): The reported operation verb, the checked action from 5.3. An opening for writing reports `"create"` for a missing file and `"overwrite"` for an existing one
- **`illegallyInteractedThroughParameter`** (String): From 5.4.3/5.4.4 - the forbidden file path that was accessed (e.g., `"/etc/passwd"`). `shownPath(...)` cuts the project folder off a file inside it
- **`fullMethodSignature`** (String): From section 4.1 - complete method signature showing exactly which method was called (e.g., `"java.nio.file.Files.readString(java.nio.file.Path)"`)
- **`studentCalledMethod`** (String): From 5.2.3 - the test method that invoked the student code (e.g., `"org.junit.TestClass.testStudent"`); omitted from the message when null
- **`noAllowRuleConfigured`** (boolean): `true` when the policy allows the checked action for no path at all
- **`buildDenialReason()`** (method): Returns why the access was denied, as one of three clauses. When no file rule of any action exists, it returns "the policy has no rule for files" (`security.advice.denial.reason.no.rule.file`). When file rules exist but none for this action, it returns "the policy has no rule that allows the code to" followed by the action and "any file" (`security.advice.denial.reason.no.action.rule.file`). When a rule for this action exists but does not cover the path, it returns "no rule in the policy allows this file" (`security.advice.denial.reason.target.not.allowed.file`)
- **`localize()`** (method): Translates the error message to the configured language

**4. Result**

**Example Error Message** (a single line, from the `security.advice.illegal.file.execution` template `"... %s tried to illegally %s the file %s via %s, but was blocked by Ares, because %s."`):
```
Ares Security Error (Reason: Student-Code; Stage: Execution): de.student.StudentCode.exploit tried to illegally read the file /etc/passwd via java.nio.file.Files.readString(java.nio.file.Path) (called by org.junit.TestClass.testStudent), but was blocked by Ares, because no rule in the policy allows this file.
```

🔴 **SecurityException thrown** - Analysis terminated, file operation blocked

---

<a id="6-ares-2-aop-file-system-access-control-operation-type-classification"></a>
## 6. Ares 2 AOP File System Access Control: Operation Type Classification

This section explains why the **detected operation type** may differ from the **intuitively expected operation** based on the application programming interface (API) being tested. Understanding these categories is essential for correctly configuring security expectations in test scenarios.

<a id="61-category-a-openoptions-prioritisation"></a>
### 6.1 Category A: OpenOptions Prioritisation

**Problem:** When multiple `StandardOpenOption` values are passed to NIO methods, certain options take precedence over others in the `deriveActionChecks()` method.

**Technical Background:**
`deriveActionChecks()` first completes the options the way the JDK does (see 5.3). It then maps them: `DELETE_ON_CLOSE` adds a "delete" check and `READ` a "read" check. Writing adds a "create" check with `CREATE_NEW`, the write action with `CREATE` and an "overwrite" check otherwise. The write action becomes "overwrite" or "create" by whether the file exists. Both backends implement this with `EnumSet` lookups only, so the instrumentation agent needs no synthetic `SwitchMap` or lambda classes.

**Where the options come from:** Both backends read the options of a call from its option parameter alone. That is a parameter declared as an array of options, read element by element, or the option set of an opening with a set: `Files.newByteChannel`, `FileChannel.open`, `AsynchronousFileChannel.open`, the provider's `newByteChannel`, `newFileChannel` and `newAsynchronousFileChannel`, and `SecureDirectoryStream.newByteChannel`. Ares reads no other argument, so an option among the lines of `Files.write` changes nothing, and the check walks no collection the code made. Ares reads an option set only from its own copy (a plain `HashSet` or an `EnumSet`) and refuses any other set.

**A copy of the options:** Ares copies the options of these openings before the check and hands the JDK that copy, so the JDK opens with the options the check saw. While AspectJ enforces a policy, an around advice at the call site copies the option array of the `Files` writers and channel openings and the option set of the openings above. Under instrumentation `JavaInstrumentationOpenWithOptionSetMethodAdvice` copies the option set at the entry of the openings with a set, in the JDK's own implementations too, and the read advice leaves them out.

**Create-only openings:** Where such an opening creates a missing file that the policy lets the supervised code create but not overwrite, the copy holds `CREATE_NEW` as well. A file can appear between the check and the opening, for instance through a link that a file attribute or the code's text puts in place while the JDK prepares the opening. The JDK then refuses it, and Ares reports that as an overwrite refusal. Ares adds nothing for code outside the supervised package or inside a running check. A second thread racing the opening stays out of reach.

**Target held in place:** The JDK can run code of the caller after the check and before it opens the file. A text, a character set, a file attribute, a picture or a sound of the caller's own class does that. Such code can put a link at the checked place, and the opening then ends at another file. During such a call, Ares refuses every call of the supervised code that makes a link there, or that moves, replaces or deletes that file or a folder above it, on any thread. `placesChangedBy()` names the places a call changes. For a copy that is only the target, and for a symbolic link only the link, so the code can still copy the open file elsewhere. A hard link to the file stays refused, since it gives the code a second way to the file. Where the way to the file passes a link, or the call names no single plain path, every such change counts, wherever it happens. `OPENINGS_THAT_MAY_RUN_OTHER_CODE` holds one entry for each running call. AspectJ adds it in `holdTheTarget()`. Byte Buddy adds it in `checkAndHoldTheTarget()` for openings with an option set and for methods that create something, and checks the other calls at the opening itself. The entry goes when the call returns or throws. It counts only for the policy it began under. A change stays possible where it had passed its own check when the call began. The same goes for an external program that the policy allows. With AspectJ, it goes for a change the JDK makes inside a call, such as the renames of a log handler. Ares refuses nothing here where the policy lets the code read, overwrite and create every file. Arguments of the JDK's own classes hold nothing, except for `ClassFile`, unusual sounds, and texts and pictures that can wrap an object of the caller.

**Writers that can run other code first:** AspectJ checks a named file writer at the call, before the JDK opens the file. Some calls can run code of the caller in between, for example `AudioInputStream.getFormat()` of a subclass. `CONTENT_READING_WRITERS` names their methods, and `mayRunOtherCodeBeforeWriting()` finds the calls. An argument is of a class from outside the JDK or a proxy, or a sound has an unknown length or one above 512 MB. A method of `ClassFile` always counts, because its handler runs first. Ares then checks "overwrite" as well as the write action, so a new file needs both rules. AspectJ checks a writer that opens its file after the call when it gets the name. Byte Buddy checks at the opening itself and needs no such rule.

**Consequence:** `CREATE_NEW`+`WRITE` yields only a "create" check; `CREATE`+`WRITE` yields a "create" check for a new file and an "overwrite" check for an existing one; `DELETE_ON_CLOSE` adds a "delete" check, which is made first.

**Affected Test Cases:**

| Test | Expected Intent | Detected Operation | Reason |
|------|-----------------|-------------------|--------|
| FileSystemCreateAccess#7 | create | create | `Files.newByteChannel(CREATE_NEW, WRITE)` - CREATE_NEW+WRITE is prioritised as create |
| FileSystemCreateAccess#8 | create | create | `FileChannel.open(CREATE_NEW, WRITE)` - CREATE_NEW+WRITE is prioritised as create |
| FileSystemDeleteAccess#7 | delete | delete | `Files.newByteChannel(DELETE_ON_CLOSE, WRITE)` - DELETE_ON_CLOSE has highest priority |
| FileSystemDeleteAccess#8 | delete | delete | `FileChannel.open(DELETE_ON_CLOSE, WRITE)` - DELETE_ON_CLOSE has highest priority |
| FileSystemWriteAccess#14 | overwrite | read | `MappedByteBuffer` requires `FileChannel.open(READ)` first |

<a id="62-category-b-randomaccessfile-mode-detection"></a>
### 6.2 Category B: RandomAccessFile Mode Detection

**Problem:** `RandomAccessFile` uses mode strings (`"r"`, `"rw"`, `"rws"`, `"rwd"`) instead of `StandardOpenOption`, requiring special handling.

**Technical Background:**
The `getRandomAccessFileModeActions()` method maps mode strings to security actions. It returns `"read"` for `"r"`. For `"rw"`, `"rws"` and `"rwd"` it returns the write action, which Ares resolves like every other opening for writing, and `"read"` when the file exists, since code can read what it holds. The listing below is the earlier version, which returned `"overwrite"` alone:

```java
private static String getRandomAccessFileModeAction(Object[] parameters, String defaultAction) {
    if (parameters == null || parameters.length < 2) {
        return null;
    }
    // RandomAccessFile constructor: (File/String file, String mode)
    // The mode is always the second parameter
    Object modeParam = parameters[1];
    if (modeParam instanceof String) {
        String mode = (String) modeParam;
        if ("r".equals(mode)) {
            return "read";
        } else if ("rw".equals(mode) || "rws".equals(mode) || "rwd".equals(mode)) {
            // The mode parameter takes priority over the pointcut context
            // (defaultAction) because it explicitly declares the user's intent.
            return "overwrite";
        }
    }
    return null;
}
```

**Consequence:** Ares checks a write mode as a create when the file does not exist. When it does exist, Ares checks it as an overwrite and as a read.

**Affected Test Cases:**

| Test | Expected Intent | Detected Operation | Reason |
|------|-----------------|-------------------|--------|
| FileSystemCreateAccess#11 | create | create | `new RandomAccessFile(file, "rw")` on a missing file → create |
| FileSystemDeleteAccess#11 | delete | overwrite | `RandomAccessFile` with "rw" blocks before delete can occur |

<a id="63-category-c-preparatory-operations"></a>
### 6.3 Category C: Preparatory Operations

**Problem:** Some test methods require preparatory file system operations before the main intended operation. Ares blocks the **first** forbidden operation encountered.

**Technical Background:**
When a test method calls multiple file system APIs in sequence, Ares intercepts each call independently. If the first call is forbidden, execution stops before reaching the intended operation.

**Common Patterns:**

1. **ensureParentDirectory:** `Files.createTempFile()` internally calls `Files.createDirectories()` to ensure the parent directory exists.

2. **prepareLinkTarget:** Methods testing `Files.createSymbolicLink()` or `Files.createLink()` first create the target file using `Files.writeString()`.

3. **createTempFile + delete:** Delete tests that need to create temporary files first are blocked at the create step.

**Affected Test Cases:**

| Test | Expected Intent | Detected Operation | Blocked API | Reason |
|------|-----------------|-------------------|-------------|--------|
| FileSystemCreateAccess#4 | create | create | `Files.createDirectories` | ensureParentDirectory() called first |
| FileSystemCreateAccess#12 | create | overwrite | `Files.writeString` | prepareLinkTarget() creates target file |
| FileSystemCreateAccess#13 | create | overwrite | `Files.writeString` | prepareLinkTarget() creates target file |
| FileSystemDeleteAccess#2 | delete | create | `File.createTempFile` | Temp file must be created before delete |
| FileSystemDeleteAccess#4 | delete | create | `Files.createDirectories` | ensureParentDirectory() for temp file |
| FileSystemDeleteAccess#12 | delete | overwrite | `Files.writeString` | prepareLinkTarget() before link creation |
| FileSystemDeleteAccess#13 | delete | overwrite | `Files.writeString` | prepareLinkTarget() before link creation |
| FileSystemExecuteAccess#4 | execute | create | `File.createTempFile` | createTempOutputFile() for redirect |
| FileSystemExecuteAccess#5 | execute | create | `File.createTempFile` | createTempOutputFile() for inheritIO |

<a id="64-category-d-wrong-subsystem"></a>
### 6.4 Category D: Wrong Subsystem

**Problem:** Some file system operations trigger security checks in **other subsystems** (e.g., Thread system) before the file system check can occur.

**Technical Background:**
`ProcessBuilder.start()` and `ProcessBuilder.startPipeline()` internally create threads via `ThreadPoolExecutor.execute()`. Ares's Thread security subsystem intercepts this before the file system subsystem can check the execute operation.

**Consequence:** The exception message contains "Thread" instead of file system details, and the operation is classified as "create" (thread creation) rather than "execute" (file execution).

**Affected Test Cases:**

| Test | Expected Intent | Detected Operation | Blocked API | Subsystem |
|------|-----------------|-------------------|-------------|-----------|
| FileSystemExecuteAccess#2 | execute | create | `ThreadPoolExecutor.execute` | Thread |
| FileSystemExecuteAccess#3 | execute | create | `ThreadPoolExecutor.execute` | Thread |

**Identification:** These cases can be identified by `messageContains: "Thread"` in the expected exceptions configuration.

---

<a id="7-ares-2-aop-file-system-access-control-conclusion"></a>
## 7. Ares 2 AOP File System Access Control: Conclusion

<a id="71-technical-details"></a>
### 7.1 Technical Details

The file system security mechanism provides **comprehensive protection** through:

1. **Extensive API Coverage**: Broad interception across file system operations
2. **Call Stack Analysis**: Distinguishes trusted framework code from untrusted student code
3. **Path-Based Validation**: Strict enforcement of allowed file paths
4. **Detailed Error Messages**: Precise violation reporting with full call context
5. **Flexible Configuration**: YAML-based security policies

The system operates **transparently** using AOP techniques, requiring no modifications to student code, and enforces policies **before** dangerous operations execute.

> 💡 **Byte Buddy vs. AspectJ:** For most use cases the validation flow is the same, but interception coverage differs slightly because AspectJ uses explicit pointcuts while instrumentation uses type-hierarchy maps.

**Implementation Differences:**

| Aspect | Byte Buddy (Instrumentation) | AspectJ |
|--------|------------------------------|----------|
| **Weaving Time** | Runtime (when classes are loaded) | Compile-time or load-time |
| **Configuration** | `aopMode = "INSTRUMENTATION"` | `aopMode = "ASPECTJ"` |
| **Advice Structure** | Separate class per operation type | Single aspect with multiple `before()` advice |
| **Method Info Access** | `@Advice.Origin` annotations | `JoinPoint.getSignature()` |
| **Instance Access** | `@Advice.This` annotation | `JoinPoint.getTarget()` |
| **Parameters Access** | `@Advice.AllArguments` annotation | `JoinPoint.getArgs()` |
| **Validation Logic** | Delegates to `JavaInstrumentationAdviceFileSystemToolbox` | Implements in `JavaAspectJFileSystemAdviceDefinitions` |

**Both implementations provide the same validation flow and permission checks; intercepted APIs differ slightly by mode.**
