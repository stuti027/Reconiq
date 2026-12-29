import assert from "node:assert/strict";
import { test } from "node:test";

import { decisionError } from "../src/contract/reviewValidation.ts";

test("approve, reject and reopen all need a note", () => {
  assert.equal(decisionError("approve", "FEE_WRITE_OFF", ""), "Notes are required before a case can be approved.");
  assert.equal(decisionError("reject", "", ""), "Notes are required before a case can be rejected.");
  assert.equal(decisionError("reopen", "", ""), "Notes are required before a case can be reopened.");
});

test("spaces and line breaks are not a note", () => {
  for (const decision of ["approve", "reject", "reopen"] as const) {
    assert.notEqual(decisionError(decision, "FEE_WRITE_OFF", " \n\t "), null);
  }
});

test("a decision with a note can be sent", () => {
  assert.equal(decisionError("approve", "FEE_WRITE_OFF", "Bank fee confirmed"), null);
  assert.equal(decisionError("reject", "", "Evidence does not fit"), null);
  assert.equal(decisionError("reopen", "", "New statement received"), null);
});

test("approving also needs an action", () => {
  assert.equal(decisionError("approve", "", "Bank fee confirmed"), "Choose an action before approving.");
});
