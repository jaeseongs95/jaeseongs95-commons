// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/**
 * A ref for what appears because of what the person just did, in the place of what had the focus: a detail instead of its list, a
 * form instead of its button. It takes the focus once, when it appears.
 */
export const takeFocus = (element: HTMLElement | null) => element?.focus();
