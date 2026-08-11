// @ts-check

import { test } from "node:test";
import assert from "node:assert/strict";

import {
    scanDocumentForReferences
} from "../../src/references/documentScanner.js";

import {
    makeDocument
} from "./helpers.js";

test("scans references inside line comments", () => {
    const scanned = scanDocumentForReferences(
        makeDocument([
            "// see documentation/a.md",
            "const x = 1; // DOC-42"
        ])
    );

    assert.equal(scanned.length, 2);
    assert.equal(scanned[0].line, 0);
    assert.equal(scanned[1].line, 1);
    assert.equal(scanned[1].reference.type, "documentation");
});

test("ignores references outside comments", () => {
    const scanned = scanDocumentForReferences(
        makeDocument([
            "const url = 'documentation/a.md';",
            "// see documentation/b.md"
        ])
    );

    assert.equal(scanned.length, 1);
    assert.equal(scanned[0].reference.file, "documentation/b.md");
});

test("scans inside multiline block comments", () => {
    const scanned = scanDocumentForReferences(
        makeDocument([
            "/*",
            " * see documentation/missing.md",
            " */"
        ])
    );

    assert.equal(scanned.length, 1);
    assert.equal(scanned[0].line, 1);
});

test("unsupported languages return no references", () => {
    const scanned = scanDocumentForReferences(
        makeDocument(["# see documentation/a.md"], "css")
    );

    assert.deepEqual(scanned, []);
});

test("marks whole-line hash comment languages", () => {
    const scanned = scanDocumentForReferences(
        makeDocument(
            ["# see documentation/a.md"],
            "python"
        )
    );

    assert.equal(scanned.length, 1);
    assert.equal(scanned[0].reference.file, "documentation/a.md");
});
