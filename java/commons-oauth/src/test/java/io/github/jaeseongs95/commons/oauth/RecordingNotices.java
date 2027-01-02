// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** What a sign-in told the person. */
final class RecordingNotices implements PkceLogin.Notices {

    final List<String> addresses = new CopyOnWriteArrayList<>();
    final List<PkceLogin.Problem> problems = new CopyOnWriteArrayList<>();
    final List<String> texts = new CopyOnWriteArrayList<>();
    final List<String> cacheReasons = new CopyOnWriteArrayList<>();
    final List<Path> cacheFolders = new CopyOnWriteArrayList<>();

    @Override
    public void authorize(String address) {
        addresses.add(address);
        texts.add(address);
    }

    @Override
    public void warn(PkceLogin.Problem problem, String causes) {
        problems.add(problem);
        texts.add(causes);
    }

    @Override
    public void cacheUnavailable(Path directory, String reason) {
        cacheFolders.add(directory);
        cacheReasons.add(reason);
        texts.add(directory + " " + reason);
    }
}
