// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts of this package, loaded the way an application loads its own.
import en from "../messages/en.json" with { type: "json" };
import ko from "../messages/ko.json" with { type: "json" };
import { type Bundles, loadTexts } from "../src/core/i18n.js";

export const bundles: Bundles = { en: () => Promise.resolve(en), ko: () => Promise.resolve(ko) };

export const texts = (locale: string): Promise<void> => loadTexts(locale, bundles, "en");
