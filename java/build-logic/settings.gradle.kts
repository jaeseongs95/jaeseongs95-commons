// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"
