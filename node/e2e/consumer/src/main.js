// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Every entry of the screen parts, whole, so the build holds all of them.
import * as core from "@jaeseongs95/commons-web";
import * as lists from "@jaeseongs95/commons-web/console";
import * as desktop from "@jaeseongs95/commons-web/console/desktop";
import * as phone from "@jaeseongs95/commons-web/console/phone";
import * as tablet from "@jaeseongs95/commons-web/console/tablet";
import * as inertia from "@jaeseongs95/commons-web/inertia";
import * as ui from "@jaeseongs95/commons-web/ui";
import en from "virtual:messages/en";
import ko from "virtual:messages/ko";
import "./app.css";

globalThis.consumer = { core, lists, desktop, phone, tablet, inertia, ui, en, ko };
