// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    environment: "jsdom",
    include: ["test/**/*.test.{ts,tsx}"],
    setupFiles: ["src/testing/setup.ts"],
    // a spy of one test never reaches the next one
    restoreMocks: true,
    testTimeout: 30_000,
    // files and tests in a random order: a test that starts from what another one left fails in some run; the seed is printed, and
    // COMMONS_TEST_SEED runs that order again
    sequence: { shuffle: true, ...(process.env.COMMONS_TEST_SEED ? { seed: Number(process.env.COMMONS_TEST_SEED) } : {}) },
    // it writes the results of the numbered tests where VERIDGER_RESULTS_OUT says, and nothing without it
    reporters: ["default", "@jaeseongs95/veridger-test-adapter/veridger-vitest-reporter.js"],
    coverage: { provider: "v8", reporter: ["lcov", "text-summary"], reportsDirectory: "coverage", include: ["src/**"] },
  },
});
