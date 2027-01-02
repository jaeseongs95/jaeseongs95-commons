// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The tests of the packed package; `npm run e2e` builds it first.
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    environment: "node",
    include: ["e2e/*.test.ts"],
    // an installation and a build
    testTimeout: 60_000,
    hookTimeout: 600_000,
    reporters: ["default", "@jaeseongs95/veridger-test-adapter/veridger-vitest-reporter.js"],
  },
});
