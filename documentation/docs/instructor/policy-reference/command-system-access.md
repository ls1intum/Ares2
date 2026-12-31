---
title: "Command System Access"
sidebar_position: 6
description: "Which external commands the supervised code may execute, and with which arguments."
---

:::tip[Simple Story]
Sometimes a pupil is allowed to ask a friend outside the room for help. The rule sheet then
names the friend and the exact words the pupil can say to them. Any other friend, and any
other words, are not allowed.

Write the friend and the words as two separate things. Written together on one line, the
whole line counts as the friend's name, and the friend you meant is not allowed at all.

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

    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "something.txt"
        readAllFiles: true
        overwriteAllFiles: true
        createAllFiles: true
        executeAllFiles: false
        deleteAllFiles: false

    regardingNetworkConnections:
      - onTheHost: "www.example.com"
        onThePort: 80
        openConnections: true
        sendData: true
        receiveData: true

# policy-focus-start
    regardingCommandExecutions:
      - executeTheCommand: "ls"
        withTheseArguments:
          - "-l"
# policy-focus-end

    regardingThreadCreations:
      - createTheFollowingNumberOfThreads: 10
        ofThisClass: "org.example.Worker"

    regardingPackageImports:
      - importTheFollowingPackage: "java.util"

    regardingTimeouts:
      - timeout: 120000
```

## Fields

Implemented by `CommandPermission` in
[`policy/policySubComponents/CommandPermission.java`](https://github.com/ls1intum/Ares2/blob/main/src/main/java/de/tum/cit/ase/ares/api/policy/policySubComponents/CommandPermission.java).

| Field | Datatype | Explanation | Example | Regex or Range |
| --- | --- | --- | --- | --- |
| `executeTheCommand` | `String` | The command this entry permits. | `ls` | Must not be `null`. Either `*`, or a command without control characters or line or paragraph separators, and without a space at either end. |
| `withTheseArguments` | `List<String>` | The arguments the command may be executed with. Stored as an unmodifiable defensive copy. | `["-l"]` | Must not be `null`. An argument must not contain a control character or a line or paragraph separator. An empty list means the command may be run without arguments; `allowWithoutArguments` is the shorthand for that. |

## Notes

`CommandPermission` accepts a plain string as well through a delegating `@JsonCreator`, so a policy may write a bare command instead of the mapping form. It is not a shorthand for a command line: `fromJson` hands a plain string to `allowWithoutArguments`, which takes the scalar as the executable in full and leaves the argument list empty. A bare `"ls -l"` therefore permits an executable literally named `ls -l`, and denies `ls` invoked with `-l`. Use the mapping form whenever arguments are involved.

A file entry with `executeAllFiles: true` narrows the permitted commands. With such an entry, a permitted command runs only if its program file lies on or below the path of one. An entry for a project folder therefore stops `ls` or `java`, whose files lie elsewhere. The path `"*"` narrows nothing. Set `executeAllFiles: false` unless you mean to restrict the programs. That value permits nothing and blocks no command by itself.

The arguments must match one by one. An allowed argument that is a relative path matches its absolute form as well, seen from the
folder the tests start in: `data.txt` covers `/exercise/data.txt` when they start in `/exercise`, and no other folder.

An entry that names its arguments permits the command only in the folder the tests start in, because the same words can mean
another file elsewhere. Student code picks another folder with `ProcessBuilder.directory(...)` or with the last argument of
`Runtime.exec(...)`. Ares compares the text of the path, so a detour such as `src/..` or a link counts as another folder. The single
argument `"*"` lets a command run in every folder, and permits every argument as well. Ares 2.2.2 and older did not check the folder. An exercise whose solution runs a command in a subfolder needs that entry now.

The argument list is copied defensively and wrapped unmodifiable, so the record is genuinely immutable and a caller cannot widen a permission after construction.
