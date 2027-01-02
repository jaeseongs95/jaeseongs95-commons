// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { messages, PACKAGE_TEXTS, precompress, themeInit } from "@jaeseongs95/commons-web/vite";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [
    react(),
    tailwindcss(),
    messages({ pageTexts: [PACKAGE_TEXTS, "src/texts"], bundles: [], languages: { en: "", ko: "_ko" } }),
    themeInit({ storageKey: "consumer.theme" }),
    precompress({ files: /^assets\/.+\.(?:js|css)$/, smallestBytes: 1024 }),
  ],
  build: { rolldownOptions: { input: "src/main.js" } },
});
