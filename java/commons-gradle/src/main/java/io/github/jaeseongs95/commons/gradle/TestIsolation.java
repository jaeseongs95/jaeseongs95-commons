// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.provider.Provider;
import org.gradle.process.JavaForkOptions;

/**
 * Isolation of a test run from the machine and the session that starts Gradle (Test.environment, Test.systemProperty:
 * <a href="https://docs.gradle.org/current/dsl/org.gradle.api.tasks.testing.Test.html">Test</a>). A forked JVM inherits the environment of the Gradle process, so without this a test could reach the
 * servers of the agent session that ran the build, and the real home folder.
 *
 * <p>A product states what else is its own: {@code <prefix>.test.isolation.folders} lists variables that name a folder of the task's own, as {@code VARIABLE:folder} entries
 * ({@code PRODUCT_STATE_DIR:state}), and {@code <prefix>.test.isolation.environment} lists variables set to a value, as {@code VARIABLE=value} entries. The variables that start with
 * the product's environment prefix are taken out with those of the agents.
 *
 * <p>The folders are per task under the module's {@code build/isolated} on every operating system, so working copies and modules that run at the same time never share a file: the product asks
 * nothing of the folders above them, so no checkout needs its test folders moved elsewhere.
 */
final class TestIsolation {
    private static final String HOST_AGENT_PREFIXES = "CLAUDE|CODEX|GEMINI|ANTIGRAVITY|ANTHROPIC|OPENAI";

    /** The variables the host agents set in their session and those of the product, which a test must not see. */
    static Pattern hostSessionVariables(String environmentPrefix) {
        String prefix = environmentPrefix.strip();
        StringBuilder pattern = new StringBuilder("(?:");
        if (!prefix.isEmpty()) {
            pattern.append(Pattern.quote(prefix)).append('|');
        }
        pattern.append(HOST_AGENT_PREFIXES).append(")(?:_.*|$)");
        return Pattern.compile(pattern.toString(), Pattern.CASE_INSENSITIVE);
    }

    private TestIsolation() {
    }

    /** A Gradle service taken by injection: the isolated folders are emptied when the task runs. */
    interface InjectedFileSystem {
        @Inject
        FileSystemOperations getFileSystem();
    }

    /** The system properties that name the isolated folders of a task, and the one that keeps its JVM off the screen. */
    static Map<String, String> systemProperties(Project project, String taskName) {
        File root = root(project);
        Map<String, String> properties = new LinkedHashMap<>();
        // user.home and java.io.tmpdir come from the OS profile, not from the environment (a child JVM does not inherit a system property, so a product that starts JVMs takes its
        // places from the variables of isolate there).
        properties.put("user.home", new File(root, taskName + "/home").getAbsolutePath());
        properties.put("java.io.tmpdir", new File(root, taskName + "/tmp").getAbsolutePath());
        properties.put(new ConsumerSettings(project.getProviders()).name("test.isolatedRoot"), root.getAbsolutePath());
        // A test run uses no screen: the test JVM is headless, and the servers it starts, which are child JVMs and do not get a system property, are told by the environment below.
        properties.put("java.awt.headless", "true");
        return properties;
    }

    /**
     * Isolates the JVM a task starts.
     *
     * @param ownerOnlyTemporary whether the temporary folder must be private to its owner: a product may take a secret only from such a place, and tests make their secrets there
     */
    static <T extends Task & JavaForkOptions> void isolate(Project project, T task, Provider<Boolean> ownerOnlyTemporary) {
        String name = task.getName();
        File root = root(project);
        File home = new File(root, name + "/home");
        File temporary = new File(root, name + "/tmp");
        // A product reads its places from the user.home property and from variables of its own; the child JVMs a test starts inherit the environment, so all of these name folders of the
        // test run and none reaches the real profile.
        ConsumerSettings settings = new ConsumerSettings(project.getProviders());
        Pattern hostSession = hostSessionVariables(settings.environmentPrefix());
        task.getEnvironment().keySet().removeIf(variable -> hostSession.matcher(variable).matches());
        WithheldEnvironment.remove(project, task);
        List.of("HOME", "USERPROFILE").forEach(variable -> state(task, variable, home.getAbsolutePath()));
        List<File> folders = new ArrayList<>(List.of(home, temporary));
        File taskRoot = new File(root, name);
        for (String entry : settings.list("test.isolation.folders", List.of())) {
            String[] pair = pair(settings.name("test.isolation.folders"), entry, ':');
            File folder = resolveIsolatedFolder(settings.name("test.isolation.folders"), taskRoot, pair[1]);
            folders.add(folder);
            state(task, pair[0], folder.getAbsolutePath());
        }
        List.of("TEMP", "TMP", "TMPDIR").forEach(variable -> state(task, variable, temporary.getAbsolutePath()));
        // The isolated folders lie inside this checkout, whose .git would make git (and a product that reads the repository it works in) see them as part of the repository; a test that needs a folder outside
        // any repository expects that of the OS temporary folder. A git ceiling stops the search for a repository at the isolated folders
        // (https://git-scm.com/docs/git#Documentation/git.txt-codeGITCEILINGDIRECTORIEScode).
        state(task, "GIT_CEILING_DIRECTORIES", root.getAbsolutePath());
        // HOME above hides the user's git configuration, but not the system one (Git for Windows keeps core.autocrlf there), which would reach every temporary repository a test makes and
        // print a line-ending warning per file. GIT_CONFIG_NOSYSTEM stops git from reading it (https://git-scm.com/docs/git#Documentation/git.txt-codeGITCONFIGNOSYSTEMcode).
        state(task, "GIT_CONFIG_NOSYSTEM", "1");
        // Additional environment variables configured by the consuming build for test runs.
        for (String entry : settings.list("test.isolation.environment", List.of())) {
            String[] pair = pair(settings.name("test.isolation.environment"), entry, '=');
            state(task, pair[0], pair[1]);
        }
        systemProperties(project, name).forEach(task::systemProperty);
        FileSystemOperations fileSystem = project.getObjects().newInstance(InjectedFileSystem.class).getFileSystem();
        task.doFirst("prepareIsolatedFolders", new PrepareFolders(fileSystem, project.getProjectDir(), root, taskRoot, List.copyOf(folders), temporary, ownerOnlyTemporary));
    }

    private static String[] pair(String property, String entry, char separator) {
        int at = entry.indexOf(separator);
        if (at <= 0 || entry.substring(0, at).isBlank()) {
            throw new GradleException(property + " lists entries as NAME" + separator + "value, not '" + entry + "'");
        }
        return new String[] {entry.substring(0, at), entry.substring(at + 1)};
    }

    /** Reserved DOS/Windows device names rejected OS-neutrally in isolated folder segments, aligned with {@code FileNames}. */
    private static final Set<String> RESERVED_DEVICE_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "CONIN$", "CONOUT$",
            "COM0", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "COM¹", "COM²", "COM³",
            "LPT0", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
            "LPT¹", "LPT²", "LPT³");

    /** Resolves a configured isolated folder strictly beneath {@code taskRoot}, refusing blank, absolute, drive-qualified, reserved device name, or escaping paths. */
    static File resolveIsolatedFolder(String property, File taskRoot, String relative) {
        if (relative.isBlank()) {
            throw new GradleException(property + " folder must not be blank");
        }
        if (relative.startsWith("/") || relative.startsWith("\\") || relative.indexOf(':') >= 0) {
            throw new GradleException(property + " folder must be a relative path inside the task's isolated directory, not '" + relative + "'");
        }
        Path relativePath;
        try {
            relativePath = Path.of(relative);
        } catch (InvalidPathException invalid) {
            throw new GradleException(property + " folder is not a valid path: '" + relative + "'", invalid);
        }
        if (relativePath.isAbsolute()) {
            throw new GradleException(property + " folder must be a relative path inside the task's isolated directory, not '" + relative + "'");
        }
        for (String segmentName : relative.split("[/\\\\]", -1)) {
            if (segmentName.isEmpty()) {
                continue;
            }
            String trimmed = segmentName.stripTrailing();
            int dot = trimmed.indexOf('.');
            String baseName = dot >= 0 ? trimmed.substring(0, dot).stripTrailing() : trimmed;
            if (RESERVED_DEVICE_NAMES.contains(baseName.toUpperCase(Locale.ROOT))) {
                throw new GradleException(property + " folder contains a reserved device name: '" + relative + "'");
            }
        }
        Path base = taskRoot.toPath().toAbsolutePath().normalize();
        Path resolved = base.resolve(relativePath).normalize();
        if (!resolved.startsWith(base) || resolved.equals(base)) {
            throw new GradleException(property + " folder escapes the task's isolated directory: '" + relative + "'");
        }
        return resolved.toFile();
    }

    private static File root(Project project) {
        return project.getLayout().getBuildDirectory().dir("isolated").get().getAsFile();
    }

    /** Sets a variable in place of one that the operating system holds to be the same: the names of a Windows environment have no case. */
    private static void state(JavaForkOptions task, String variable, String value) {
        task.getEnvironment().keySet().removeIf(variable::equalsIgnoreCase);
        task.environment(variable, value);
    }

    /**
     * The folders of an earlier run are emptied before this one starts: a test run that left its temporary files behind would otherwise add them to the next run's, and the folder grew by every
     * run. The work is Gradle's injectable {@code FileSystemOperations.delete}: a file it cannot delete fails the task, it is not skipped, and it also deletes the read-only files git makes
     * under .git/objects. The action holds this service and local files, no project object, which the configuration cache could not store
     * (<a href="https://docs.gradle.org/current/userguide/configuration_cache_requirements.html">configuration cache requirements</a>).
     */
    private record PrepareFolders(FileSystemOperations fileSystem, File projectDir, File root, File taskRoot, List<File> folders, File temporary,
            Provider<Boolean> ownerOnlyTemporary) implements Action<Task> {
        @Override
        public void execute(Task task) {
            Path projectDirPath = projectDir.toPath().toAbsolutePath().normalize();
            Path rootPath = root.toPath().toAbsolutePath().normalize();
            Path taskRootPath = taskRoot.toPath().toAbsolutePath().normalize();
            try {
                requireSafeHierarchy(projectDirPath, rootPath, taskRootPath, folders);
                fileSystem.delete(delete -> delete.delete(folders));
                requireSafeHierarchy(projectDirPath, rootPath, taskRootPath, folders);
                for (File folder : folders) {
                    Files.createDirectories(folder.toPath());
                }
                requireSafeHierarchy(projectDirPath, rootPath, taskRootPath, folders);
                if (ownerOnlyTemporary.get()) {
                    makeOwnerOnly(temporary.toPath());
                }
            } catch (IOException failure) {
                throw new GradleException("Cannot prepare the isolated folders of " + task.getPath(), failure);
            }
        }
    }

    /**
     * Refuses symbolic links, Windows NTFS junctions ({@code isOther()}), or non-directory files anywhere from {@code projectDir} down through {@code root} (for example
     * {@code <projectDir>/build} and {@code <projectDir>/build/isolated}), {@code taskRoot}, and every intermediate or leaf segment beneath {@code taskRoot} before deleting,
     * creating, or changing permissions on isolated folders.
     */
    private static void requireSafeHierarchy(Path projectDirPath, Path rootPath, Path taskRootPath, List<File> folders) throws IOException {
        if (!rootPath.startsWith(projectDirPath) || rootPath.equals(projectDirPath)) {
            throw new GradleException("Isolated directory escapes project directory: " + rootPath);
        }
        if (!taskRootPath.startsWith(rootPath) || taskRootPath.equals(rootPath)) {
            throw new GradleException("Isolated task root escapes the isolated directory: " + taskRootPath);
        }
        Path realProjectDir = projectDirPath.toRealPath();
        boolean rootExists = requirePlainSegments(projectDirPath, rootPath);
        Path realRoot = rootExists ? rootPath.toRealPath() : null;
        if (realRoot != null && (!realRoot.startsWith(realProjectDir) || realRoot.equals(realProjectDir))) {
            throw new GradleException("Isolated directory real path escapes project directory: " + rootPath);
        }
        boolean taskRootExists = rootExists && requirePlainSegments(rootPath, taskRootPath);
        Path realTaskRoot = taskRootExists ? taskRootPath.toRealPath() : null;
        if (realTaskRoot != null && (!realTaskRoot.startsWith(realRoot) || realTaskRoot.equals(realRoot))) {
            throw new GradleException("Isolated task root escapes the isolated directory: " + taskRootPath);
        }
        for (File folder : folders) {
            Path target = folder.toPath().toAbsolutePath().normalize();
            if (!target.startsWith(taskRootPath) || target.equals(taskRootPath)) {
                throw new GradleException("Isolated folder escapes task root: " + target);
            }
            if (realTaskRoot == null) {
                continue;
            }
            if (requirePlainSegments(taskRootPath, target)) {
                Path realTarget = target.toRealPath();
                if (!realTarget.startsWith(realTaskRoot) || realTarget.equals(realTaskRoot)) {
                    throw new GradleException("Isolated folder real path escapes task root: " + target);
                }
            }
        }
    }

    private static boolean requirePlainSegments(Path ancestor, Path descendant) throws IOException {
        Path cursor = ancestor;
        for (Path part : ancestor.relativize(descendant)) {
            cursor = cursor.resolve(part);
            if (!requirePlainDirectoryIfExists(cursor)) {
                return false;
            }
        }
        return true;
    }

    private static boolean requirePlainDirectoryIfExists(Path path) throws IOException {
        BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return false;
        }
        if (attrs.isSymbolicLink() || attrs.isOther()) {
            throw new GradleException("Isolated directory path must not be a symbolic link or reparse point: " + path);
        }
        if (!attrs.isDirectory()) {
            throw new GradleException("Isolated directory path is not a directory: " + path);
        }
        return true;
    }

    /**
     * Makes a folder private to its owner and reads the answer back. How is the answer of the file store, as a product's own check of an owner-only folder asks it: permission bits when the store has them, else an access
     * list; it is not decided by the name of the operating system.
     */
    private static void makeOwnerOnly(Path folder) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isDirectory() || attrs.isSymbolicLink() || attrs.isOther()) {
            throw new FileSystemException(folder.toString(), null, "isolated temporary folder must be a plain directory");
        }
        if (Files.getFileStore(folder).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> ownerOnly = PosixFilePermissions.fromString("rwx------");
            Files.setPosixFilePermissions(folder, ownerOnly);
            if (!Files.getPosixFilePermissions(folder, LinkOption.NOFOLLOW_LINKS).equals(ownerOnly)) {
                throw new FileSystemException(folder.toString(), null, "the permission bits of the owner alone were not kept");
            }
            return;
        }
        if (!Files.getFileStore(folder).supportsFileAttributeView(AclFileAttributeView.class)) {
            throw new FileSystemException(folder.toString(), null, "the file store has neither permission bits nor an access list");
        }
        AclFileAttributeView view = Files.getFileAttributeView(folder, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        var owner = Files.getOwner(folder, LinkOption.NOFOLLOW_LINKS);
        Set<AclEntryFlag> inheritance = Set.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
        view.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner).setPermissions(EnumSet.allOf(AclEntryPermission.class)).setFlags(inheritance).build()));
        List<AclEntry> kept = view.getAcl();
        if (kept.size() != 1 || kept.getFirst().type() != AclEntryType.ALLOW || !kept.getFirst().principal().equals(owner) || !kept.getFirst().flags().containsAll(inheritance)) {
            throw new FileSystemException(folder.toString(), null, "the inheritable access list of the owner alone was not kept");
        }
    }
}
