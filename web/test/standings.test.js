const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { join } = require("node:path");
const { test } = require("node:test");
const { runInNewContext } = require("node:vm");

// Run the viewer's inline script without making a Firestore request.
const page = readFileSync(join(__dirname, "../public/index.html"), "utf8");
const script = page.match(/<script>(.*?)<\/script>/s)[1];

function renderTables(players) {
  const app = {};
  const viewer = {
    window: { location: { pathname: "/" } },
    document: { getElementById: () => app, querySelectorAll: () => [] },
  };
  runInNewContext(script, viewer);
  viewer.render({
    players,
    tiebreakConfig: "BUCHHOLZ,SONNEBORN_BERGER,WINS",
    pairings: [{ roundNumber: 1, board: 1, whitePlayerId: 7, blackPlayerId: 42, result: "BLACK_WINS" }],
  });

  function rows(panel) {
    const table = app.innerHTML.split(`id="${panel}"`)[1].split("</table>")[0];
    return Array.from(table.matchAll(/<tr[^>]*>(.*?)<\/tr>/gs), row =>
      Array.from(row[1].matchAll(/<t[hd][^>]*>(.*?)<\/t[hd]>/gs), cell => cell[1]));
  }
  return { standings: rows("standings").slice(1), crossTable: rows("crosstable") };
}

const amara = { id: 42, name: "Amara", score: 4, tiebreak: 12, tiebreak2: 9, tiebreak3: 3, rating: 1600 };
const ben = { id: 7, name: "Ben", score: 4, tiebreak: 12, tiebreak2: 8, tiebreak3: 3, rating: 1800 };

test("second tie-break outranks rating in standings and cross-table numbering", () => {
  const { standings, crossTable } = renderTables([amara, ben]);
  assert.deepEqual(standings.map(row => row.slice(0, 2)), [["1", "Amara"], ["2", "Ben"]]);
  assert.deepEqual(crossTable, [
    ["#", "Player", "1", "2", "Pts"],
    ["1", "Amara", "X", "1", "4"],
    ["2", "Ben", "0", "X", "4"],
  ]);
});

test("third tie-break outranks rating", () => {
  const { standings, crossTable } = renderTables([amara, { ...ben, tiebreak2: 9, tiebreak3: 2 }]);
  assert.deepEqual(standings.map(row => row[1]), ["Amara", "Ben"]);
  assert.deepEqual(crossTable.slice(1).map(row => row[1]), ["Amara", "Ben"]);
});

test("fully tied players keep their published order", () => {
  const { standings, crossTable } = renderTables([ben, { ...amara, tiebreak2: 8, rating: 1800 }]);
  assert.deepEqual(standings.map(row => row[1]), ["Ben", "Amara"]);
  assert.deepEqual(crossTable.slice(1).map(row => row[1]), ["Ben", "Amara"]);
});

test("published ranks are authoritative even when later tie-break values are missing", () => {
  const { standings, crossTable } = renderTables([
    { id: 42, name: "Amara", score: 4, tiebreak: 12, rating: 1600 },
    { id: 7, name: "Ben", score: 4, tiebreak: 12, rating: 1800 },
  ]);
  assert.deepEqual(standings.map(row => row[1]), ["Amara", "Ben"]);
  assert.deepEqual(crossTable.slice(1).map(row => row[1]), ["Amara", "Ben"]);
});
