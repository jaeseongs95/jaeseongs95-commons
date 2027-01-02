# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2027 Jaeseong Song
"""The shell scripts and ``python/run.sh``, run with bash. curl and jcmd are stood in for, so no test reaches a network."""

import hashlib
import tempfile
import unittest
from pathlib import Path

import shells

SHELL = shells.ROOT / "shell"
BODY = "the released file"
DIGEST = hashlib.sha256(BODY.encode()).hexdigest()
OTHER = "0" * 64
URL = "https://releases.example.invalid/tool"


class FetchPinnedTest(unittest.TestCase):
    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.target = self.folder / "tool"
        self.log = self.folder / "calls"
        shells.program(self.folder, "curl", '''while (($#)); do
  if [[ "$1" == --output ]]; then out="$2"; shift; fi
  shift
done
echo called >> "$FAKE_LOG"
printf '%s' "$FAKE_BODY" > "$out"
''')

    def fetch(self, *arguments, body=BODY):
        return shells.run(SHELL / "fetch-pinned.sh", *arguments, programs=self.folder,
                          environment={"FAKE_LOG": self.log.as_posix(), "FAKE_BODY": body})

    def calls(self):
        return self.log.read_text().count("called") if self.log.exists() else 0

    # TODO-CASE a download with an accepted digest stays and is not downloaded again
    def test_an_accepted_file_stays_and_is_taken_by_the_next_run(self):
        first = self.fetch(self.target.as_posix(), URL, OTHER, DIGEST)
        self.assertEqual(0, first.returncode, first.stdout + first.stderr)
        self.assertEqual(BODY, self.target.read_text())
        self.assertIn(DIGEST, first.stdout)

        second = self.fetch(self.target.as_posix(), URL, DIGEST, body="changed")
        self.assertEqual(0, second.returncode, second.stdout + second.stderr)
        self.assertEqual((BODY, 1), (self.target.read_text(), self.calls()))

    # TODO-CASE a download with another digest is removed and fails
    def test_a_download_with_another_digest_is_removed(self):
        result = self.fetch(self.target.as_posix(), URL, OTHER)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertFalse(self.target.exists())
        self.assertIn("is not accepted", result.stdout)

    # TODO-CASE a file with another digest at the place is downloaded again
    def test_a_file_with_another_digest_at_the_place_is_downloaded_again(self):
        self.target.write_text("left by another run")

        result = self.fetch(self.target.as_posix(), URL, DIGEST)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual((BODY, 1), (self.target.read_text(), self.calls()))

    # TODO-CASE arguments that name no digest or no https address are refused before any download
    def test_wrong_arguments_are_refused_before_any_download(self):
        target = self.target.as_posix()
        for arguments in ((), (target, URL), (target, URL, "abc"), (target, URL, DIGEST.upper()),
                          (target, "http://releases.example.invalid/tool", DIGEST),
                          (target, "file:///etc/hosts", DIGEST)):
            with self.subTest(arguments=arguments):
                self.assertEqual(2, self.fetch(*arguments).returncode)
        self.assertEqual(0, self.calls())


class HideAddressTest(unittest.TestCase):
    @staticmethod
    def masks(address):
        result = shells.run(SHELL / "hide-address.sh", environment={"HIDE_ADDRESS": address})
        assert result.returncode == 0, result.stderr
        return [line.removeprefix("::add-mask::") for line in result.stdout.splitlines()]

    # TODO-CASE an empty address hides nothing
    def test_an_empty_address_hides_nothing(self):
        for address in ("", "   ", "https://"):
            with self.subTest(address=address):
                self.assertEqual([], self.masks(address))

    # TODO-CASE every part of an address is masked once
    def test_every_part_of_an_address_is_masked_once(self):
        self.assertEqual(["host.invalid:8443", "host.invalid"], self.masks("  https://host.invalid:8443/base/path "))
        self.assertEqual(["host.invalid"], self.masks("host.invalid"))
        self.assertEqual(["user:s3cret@host.invalid:8443", "host.invalid:8443", "host.invalid", "s3cret"],
                         self.masks("https://user:s3cret@host.invalid:8443/"))

    # TODO-CASE the host of an address in brackets is masked without them
    def test_the_host_of_an_address_in_brackets_is_masked(self):
        masks = self.masks("https://[2001:db8::1]:8443/")

        self.assertEqual(["[2001:db8::1]:8443", "2001:db8::1"], masks[:2])


class ThreadDumpsTest(unittest.TestCase):
    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        shells.program(self.folder, "jcmd", '''if [[ "$1" == -l ]]; then echo "123 app.Main"; else echo "threads of $1 $2"; fi
''')

    # TODO-CASE the threads of every java program are written after the minutes
    def test_the_threads_of_every_program_are_written(self):
        result = shells.run(SHELL / "thread-dumps.sh", "0", programs=self.folder)

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["== process 123", "threads of 123 Thread.print"], result.stdout.splitlines()[1:])

    # TODO-CASE only a whole number of minutes is taken and nothing of another argument runs
    def test_only_a_number_of_minutes_is_taken(self):
        marker = self.folder / "ran"
        for arguments in ((), ("",), ("1+1",), ("-1",), (f'a[$(touch "{marker.as_posix()}")]',), ("1", "2")):
            with self.subTest(arguments=arguments):
                result = shells.run(SHELL / "thread-dumps.sh", *arguments, programs=self.folder)
                self.assertEqual(2, result.returncode)
        self.assertFalse(marker.exists())


class RunTest(unittest.TestCase):
    # TODO-CASE the runner of the actions runs a command of this checkout and not one of the folder it is called from
    def test_a_command_of_this_checkout_runs_whatever_the_folder_holds(self):
        folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        (folder / "commons_repo").mkdir()
        (folder / "commons_repo" / "__init__.py").write_text("raise SystemExit(7)\n")
        script = shells.ROOT / "python" / "run.sh"

        clean = shells.run(script, "commit_hygiene", "--branch=develop", cwd=folder)
        marker = shells.run(script, "commit_hygiene", "--branch=D:/work/x", cwd=folder)

        self.assertEqual(0, clean.returncode, clean.stderr)
        self.assertEqual(1, marker.returncode, marker.stderr)
        self.assertIn("workstation path", marker.stderr)
