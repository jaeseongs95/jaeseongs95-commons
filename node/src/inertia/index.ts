// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The entry "@jaeseongs95/commons-web/inertia".
export { consoleStores, type ConsoleOptions, type ConsoleStores, type FirstPage, type PageCode, type Shell } from "./running.js";
export { startConsole } from "./start.js";
export * from "./props.js";
export { ask } from "./ask.js";
export { guardedSend } from "./send.js";
export { askedFor, asAsked, sameChoices, sortAsAsked, stepAsAsked, useAsked, visitUnderWay } from "./asked.js";
export { askedNow, dropPage, forgetPages, keepPage, keptPage, type Kept, type ShownPage, type Ticket } from "./page-cache.js";
export { CHECK_LIMIT_MS, check, keptVisit, retry, saysTheSame, sessionEnded } from "./page-visits.js";
export { cameFromHere, postOnce } from "./requests.js";
export * from "./page-code.js";
export * from "./fetch-ahead.js";
export * from "./link.js";
export * from "./once.js";
export * from "./poll.js";
export * from "./form.js";
export * from "./typed-confirm.js";
export * from "./confirm.js";
export { type ReauthPaths, Reauth, StepUp, type StepUpState } from "./reauth.js";
export { claimRefusal, PageRefusal, refusalClaimed, RefusalNotice } from "./refusal.js";
export * from "./save-answer.js";
export * from "./shallow-tab.js";
export * from "./standing.js";
export * from "./trouble.js";
