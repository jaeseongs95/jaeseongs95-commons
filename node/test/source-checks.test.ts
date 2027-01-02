// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the sources of the screens hold: no failure is swallowed, and every table that they draw has a name.
import { readdirSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { parseSync, Visitor, type ESTree } from "vite";
import { describe, expect, test } from "vitest";

veridgerKind("UNIT");

const src = resolve(import.meta.dirname, "..", "src");

/** The layers that run in a browser; `vite` and `testing` are tools. */
const SCREENS = ["core", "ui", "inertia", "console"];

function sources(): { file: string; code: string }[] {
  return SCREENS.flatMap((layer) =>
    readdirSync(join(src, layer), { recursive: true, encoding: "utf8" })
      .filter((name) => /\.tsx?$/.test(name))
      .map((name) => ({ file: `${layer}/${name}`, code: readFileSync(join(src, layer, name), "utf8") })),
  );
}

function parsed(file: string, code: string): ESTree.Program {
  const result = parseSync(file, code);
  if (result.errors.length > 0) throw new Error(`${file} cannot be parsed: ${result.errors[0]!.message}`);
  return result.program;
}

/** What is known after a statement: the failure is told, a way ended without telling it, or the next statement decides. */
type Way = "told" | "silent" | "open";

const textOf = (code: string, node: { start: number; end: number }) => code.slice(node.start, node.end);

/** Whether the condition names one expected failure: its own type, or a request that was aborted. */
function expected(code: string, condition: ESTree.Expression, name: string): boolean {
  if (condition.type === "ParenthesizedExpression") return expected(code, condition.expression, name);
  if (condition.type === "BinaryExpression" && condition.operator === "instanceof") {
    return textOf(code, condition.left) === name && !["Error", "Object", "DOMException"].includes(textOf(code, condition.right));
  }
  const text = textOf(code, condition);
  return /(?:^|\.)signal\.aborted$/.test(text) && !text.startsWith(`${name}.`);
}

/** Whether the call logs the caught failure itself. */
function logs(code: string, call: ESTree.Expression, name: string): boolean {
  return (
    call.type === "CallExpression" &&
    /^(?:console\.(?:error|warn)|(?:window\.)?reportError)$/.test(textOf(code, call.callee)) &&
    call.arguments.some((argument) => argument.type === "Identifier" && argument.name === name)
  );
}

function walk(code: string, statements: ESTree.Statement[], name: string): Way {
  for (const statement of statements) {
    const way = step(code, statement, name);
    if (way !== "open") return way;
  }
  return "open";
}

function step(code: string, statement: ESTree.Statement, name: string): Way {
  switch (statement.type) {
    case "BlockStatement":
      return walk(code, statement.body, name);
    case "ThrowStatement":
      return "told";
    case "ReturnStatement":
    case "BreakStatement":
    case "ContinueStatement":
      return "silent";
    case "ExpressionStatement":
      return logs(code, statement.expression, name) ? "told" : "open";
    case "IfStatement": {
      const met = step(code, statement.consequent, name);
      const unmet = statement.alternate ? step(code, statement.alternate, name) : "open";
      const test = statement.test;
      if (expected(code, test, name)) return unmet;
      if (test.type === "UnaryExpression" && test.operator === "!" && expected(code, test.argument, name)) return met;
      if (met === "silent" || unmet === "silent") return "silent";
      return met === "told" && unmet === "told" ? "told" : "open";
    }
    case "VariableDeclaration":
    case "EmptyStatement":
      return "open";
    default:
      // the ways inside a loop, a switch or a try are not followed, so one that can be left counts as a silent way
      return /\b(?:return|break|continue)\b/.test(textOf(code, statement)) ? "silent" : "open";
  }
}

/** Whether the handler of a rejected promise logs or throws on every way. */
function handles(code: string, handler: ESTree.Argument): boolean {
  if (handler.type !== "ArrowFunctionExpression" && handler.type !== "FunctionExpression") return false;
  const caught = handler.params[0];
  if (caught?.type !== "Identifier" || !handler.body) return false;
  return handler.body.type === "BlockStatement"
    ? walk(code, handler.body.body, caught.name) === "told"
    : logs(code, handler.body, caught.name);
}

/** The catch blocks and rejection handlers of a source, and those of them that swallow the failure. */
function failures(file: string, code: string): { found: number; swallowed: string[] } {
  let found = 0;
  const swallowed: string[] = [];
  const handler = (told: boolean, node: { start: number; end: number }) => {
    found += 1;
    if (!told) swallowed.push(`${file}: ${textOf(code, node).replace(/\s+/g, " ")}`);
  };
  new Visitor({
    CatchClause(node) {
      handler(node.param?.type === "Identifier" && walk(code, node.body.body, node.param.name) === "told", node);
    },
    CallExpression(node) {
      if (node.callee.type !== "MemberExpression" || node.callee.property.type !== "Identifier") return;
      const method = node.callee.property.name;
      const rejected = method === "catch" ? node.arguments[0] : method === "then" ? node.arguments[1] : undefined;
      if (rejected) handler(handles(code, rejected), node);
    },
  }).visit(parsed(file, code));
  return { found, swallowed };
}

/** The tables that a source draws, and those of them without a caption, an aria-label or an aria-labelledby. */
function tables(file: string, code: string): { found: number; unnamed: string[] } {
  let found = 0;
  const unnamed: string[] = [];
  new Visitor({
    JSXElement(node) {
      const opening = node.openingElement;
      if (opening.name.type !== "JSXIdentifier" || opening.name.name !== "table") return;
      found += 1;
      const labelled = opening.attributes.some(
        (attribute) =>
          attribute.type === "JSXAttribute" && attribute.name.type === "JSXIdentifier" && ["aria-label", "aria-labelledby"].includes(attribute.name.name) && attribute.value !== null,
      );
      const captioned = node.children.some(
        (child) => child.type === "JSXElement" && child.openingElement.name.type === "JSXIdentifier" && child.openingElement.name.name === "caption" && child.children.length > 0,
      );
      if (!labelled && !captioned) unnamed.push(`${file}: ${textOf(code, opening)}`);
    },
  }).visit(parsed(file, code));
  return { found, unnamed };
}

// TODO-CASE every catch block and rejection handler of the screen sources logs the caught failure or throws on every way, and there is at least one to check
test("no screen source swallows a failure", () => {
  const checked = sources().map(({ file, code }) => failures(file, code));

  expect(checked.reduce((sum, one) => sum + one.found, 0)).toBeGreaterThan(0);
  expect(checked.flatMap((one) => one.swallowed)).toEqual([]);
});

// TODO-CASE every table that a screen source draws has a caption or a label, and there is at least one to check
test("every table that the screens draw has a name", () => {
  const checked = sources().map(({ file, code }) => tables(file, code));

  expect(checked.reduce((sum, one) => sum + one.found, 0)).toBeGreaterThan(0);
  expect(checked.flatMap((one) => one.unnamed)).toEqual([]);
});

describe("the checks themselves", () => {
  // TODO-CASE a handler with a way that neither logs the failure itself nor throws is found
  test.each([
    "try { a(); } catch (e) {}",
    "try { a(); } catch { console.error('failed'); }",
    "try { a(); } catch (e) { /* console.error(e) */ }",
    "try { a(); } catch (e) { show('throw'); }",
    "try { a(); } catch (e) { console.error('failed e'); }",
    "try { a(); } catch (e) { console.error('failed', e.message); }",
    "try { a(); } catch (e) { return; console.error('failed', e); }",
    "try { a(); } catch (e) { if (busy) { console.error('failed', e); } }",
    "try { a(); } catch (e) { if (e instanceof Error) { return; } console.error('failed', e); }",
    "try { a(); } catch (e) { if (e.signal.aborted) { return; } console.error('failed', e); }",
    "try { a(); } catch (e) { for (;;) { return; } }",
    "load().catch(() => null);",
    "load().catch(noop);",
    "load().then(show, (e) => { show(e); });",
  ])("finds the swallowed failure of %s", (code) => {
    expect(failures("a.ts", code).swallowed).toHaveLength(1);
  });

  // TODO-CASE a handler that logs or throws on every way, or passes only an expected failure over, is accepted
  test.each([
    "try { a(); } catch (e) { console.error('failed', e); }",
    "try { a(); } catch (e) { throw e; }",
    "try { a(); } catch (e) { if (b) { console.warn('one', e); } else { throw e; } }",
    "try { a(); } catch (e) { if (!(e instanceof URIError)) throw e; return b; }",
    "try { a(); } catch (e) { if (request.signal.aborted) return; console.error('failed', e); }",
    "load().catch((e) => console.error('failed', e));",
    "load().then(show, (e) => { throw e; });",
  ])("accepts the told failure of %s", (code) => {
    expect(failures("a.ts", code)).toEqual({ found: 1, swallowed: [] });
  });

  // TODO-CASE a table without a caption with words and without a label is found, a named one is accepted
  test("tells a table without a name from a named one", () => {
    const named = '<><table><caption>{label}</caption></table><table aria-label="a" /><table aria-labelledby="a" /></>';
    const unnamed = "<><table /><table><caption /></table><table><tbody /></table></>";

    expect(tables("a.tsx", named)).toEqual({ found: 3, unnamed: [] });
    expect(tables("a.tsx", unnamed).unnamed).toHaveLength(3);
  });
});
