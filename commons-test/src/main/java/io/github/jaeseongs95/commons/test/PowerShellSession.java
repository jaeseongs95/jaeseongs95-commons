// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

/**
 * One Windows PowerShell for the test JVM, which runs the fixture scripts of the Windows-only tests one after another: the states those tests need (a name Java cannot make, a
 * reparse point of a third-party tag, a file left delete-pending behind an open handle) are made by Win32 calls that the JDK does not offer. A PowerShell start is seconds when
 * the machine is busy, and a script that declares a type with {@code Add-Type} compiles it again in each new PowerShell; in one session the start is paid once and a type, once
 * declared, stays.
 *
 * <p>A script runs in a scope of its own (its variables are gone after it), with the variables {@code environment} names set in the process for it alone; what must outlive a
 * script (an open handle) is kept in a {@code $global:} variable. It ends with exit code 0 when it ran and 1 when it threw, and its output (the error's text for a throw) comes back
 * with it. A script that does not end within its bound ends the session; the next call starts a new one.
 */
public final class PowerShellSession {
    /** What a script did: 0 when it ran, 1 when it threw; and what it wrote. */
    public record Result(int exit, String output) {
    }

    private static final String DONE = "FIXTURE-SESSION-DONE ";
    /** The loop the session runs: one request per line of standard input (the script and the variables, Base64 of UTF-8), one answer line per request. */
    private static final String LOOP = """
            $ProgressPreference = 'SilentlyContinue'
            $utf8 = New-Object System.Text.UTF8Encoding $false
            while ($true) {
                $line = [Console]::In.ReadLine()
                if ($line -eq $null -or $line.Length -eq 0) { break }
                $parts = $line.Split(' ')
                $script = $utf8.GetString([Convert]::FromBase64String($parts[0]))
                $names = @()
                for ($i = 1; $i + 1 -lt $parts.Length; $i += 2) {
                    $name = $utf8.GetString([Convert]::FromBase64String($parts[$i]))
                    [Environment]::SetEnvironmentVariable($name, $utf8.GetString([Convert]::FromBase64String($parts[$i + 1])))
                    $names += $name
                }
                $code = 0
                try {
                    $said = & ([scriptblock]::Create($script)) 2>&1 | Out-String
                } catch {
                    $said = $_ | Out-String
                    $code = 1
                }
                foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $null) }
                [Console]::Out.WriteLine('FIXTURE-SESSION-DONE ' + $code + ' ' + [Convert]::ToBase64String($utf8.GetBytes([string]$said)))
                [Console]::Out.Flush()
            }
            """;

    private static @Nullable PowerShellSession shared;

    private final Process process;
    private final OutputStream requests;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
    /** Set when the session was ended: a process that was destroyed may still be alive for a while (Process.destroyForcibly), and must not be handed out again. */
    private volatile boolean ended;

    private PowerShellSession(Process process) {
        this.process = process;
        this.requests = process.getOutputStream();
        Thread.ofVirtual().start(() -> {
            // Read in the machine's code page, which a console program writes in; the answer lines are ASCII either way.
            try (BufferedReader reader = process.inputReader()) {
                for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                    lines.add(line);
                }
            } catch (IOException ended) {
                // the session is over
            }
        });
    }

    /** The session of this JVM, started at the first call (and again after one was ended). */
    public static synchronized PowerShellSession shared() throws IOException {
        PowerShellSession current = shared;
        if (current == null || current.ended || !current.process.isAlive()) {
            ProcessBuilder builder = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand",
                    Base64.getEncoder().encodeToString(LOOP.getBytes(StandardCharsets.UTF_16LE))).redirectErrorStream(true);
            // PowerShell keeps a cache of the modules it has looked into under the local application data folder, which Windows finds from the user's profile folder; a test
            // run moves that folder (USERPROFILE) to an isolated one that has no AppData, the lookup then gives an empty path, and the cache was written relative to the working
            // directory, into the checkout. The cache is given a place in the run's temporary folder, and the session runs there.
            Path temporary = Path.of(System.getProperty("java.io.tmpdir"));
            builder.directory(temporary.toFile());
            builder.environment().put("PSModuleAnalysisCachePath", temporary.resolve("powershell-module-analysis-cache").toString());
            current = new PowerShellSession(builder.start());
            shared = current;
        }
        return current;
    }

    /** Ends the session of this JVM, when one was started: {@link PowerShellSessionEnd} calls it once the tests are over. */
    static synchronized void endShared() {
        PowerShellSession current = shared;
        if (current != null) {
            current.end();
            shared = null;
        }
    }

    /** Runs {@code script} with the process variables {@code environment} set for it, and waits for it at most {@code bound}. */
    public synchronized Result run(String script, Map<String, String> environment, Duration bound) throws IOException {
        StringBuilder request = new StringBuilder(encode(script));
        environment.forEach((name, value) -> request.append(' ').append(encode(name)).append(' ').append(encode(value)));
        requests.write((request + "\n").getBytes(StandardCharsets.US_ASCII));
        requests.flush();
        StringBuilder stray = new StringBuilder();
        long deadline = System.nanoTime() + bound.toNanos();
        try {
            for (;;) {
                String line = lines.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                if (line == null) {
                    end();
                    return new Result(1, "Windows PowerShell did not finish within " + bound.toSeconds() + " s; the session was ended. " + stray);
                }
                if (line.startsWith(DONE)) {
                    String[] answer = line.substring(DONE.length()).split(" ", 2);
                    String said = answer.length < 2 ? "" : new String(Base64.getDecoder().decode(answer[1]), StandardCharsets.UTF_8);
                    return new Result(Integer.parseInt(answer[0]), stray + said);
                }
                stray.append(line).append('\n');
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            end();
            throw new IOException("Interrupted while a fixture script ran", interrupted);
        }
    }

    private static String encode(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Ends the session and the processes it started. */
    private void end() {
        ended = true;
        try {
            requests.close();
        } catch (IOException gone) {
            // already gone
        }
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        } catch (InterruptedException interrupted) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
