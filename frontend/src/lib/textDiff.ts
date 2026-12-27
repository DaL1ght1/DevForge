export type DiffLine =
  | { kind: "same"; text: string; oldNo: number; newNo: number }
  | { kind: "add"; text: string; newNo: number }
  | { kind: "del"; text: string; oldNo: number };

export type DiffHunk = { lines: DiffLine[]; skippedBefore: number };

/** Above this many lines on either side the quadratic table gets too big for a browser tab. */
export const MAX_DIFF_LINES = 4000;

function split(text: string): string[] {
  if (text === "") return [];
  const lines = text.replace(/\r\n/g, "\n").split("\n");
  if (lines[lines.length - 1] === "") lines.pop();
  return lines;
}

/** Line diff by longest common subsequence, after trimming the shared head and tail. */
export function diffLines(before: string, after: string): DiffLine[] | null {
  const a = split(before);
  const b = split(after);
  if (a.length > MAX_DIFF_LINES || b.length > MAX_DIFF_LINES) return null;

  let start = 0;
  while (start < a.length && start < b.length && a[start] === b[start]) start++;
  let endA = a.length;
  let endB = b.length;
  while (endA > start && endB > start && a[endA - 1] === b[endB - 1]) {
    endA--;
    endB--;
  }

  const n = endA - start;
  const m = endB - start;
  const table = Array.from({ length: n + 1 }, () => new Uint32Array(m + 1));
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      table[i][j] =
        a[start + i] === b[start + j]
          ? table[i + 1][j + 1] + 1
          : Math.max(table[i + 1][j], table[i][j + 1]);
    }
  }

  const out: DiffLine[] = [];
  for (let k = 0; k < start; k++)
    out.push({ kind: "same", text: a[k], oldNo: k + 1, newNo: k + 1 });
  let i = 0;
  let j = 0;
  while (i < n || j < m) {
    if (i < n && j < m && a[start + i] === b[start + j]) {
      out.push({
        kind: "same",
        text: a[start + i],
        oldNo: start + i + 1,
        newNo: start + j + 1,
      });
      i++;
      j++;
    } else if (j < m && (i === n || table[i][j + 1] > table[i + 1][j])) {
      out.push({ kind: "add", text: b[start + j], newNo: start + j + 1 });
      j++;
    } else {
      out.push({ kind: "del", text: a[start + i], oldNo: start + i + 1 });
      i++;
    }
  }
  for (let k = 0; k < a.length - endA; k++) {
    out.push({
      kind: "same",
      text: a[endA + k],
      oldNo: endA + k + 1,
      newNo: endB + k + 1,
    });
  }
  return out;
}

/** Keeps changed lines plus `context` lines around them; long unchanged runs collapse. */
export function hunks(lines: DiffLine[], context = 3): DiffHunk[] {
  const keep = new Array<boolean>(lines.length).fill(false);
  lines.forEach((line, i) => {
    if (line.kind === "same") return;
    for (
      let k = Math.max(0, i - context);
      k <= Math.min(lines.length - 1, i + context);
      k++
    )
      keep[k] = true;
  });
  const result: DiffHunk[] = [];
  let skipped = 0;
  let current: DiffHunk | null = null;
  lines.forEach((line, i) => {
    if (!keep[i]) {
      skipped++;
      current = null;
      return;
    }
    if (!current) {
      current = { lines: [], skippedBefore: skipped };
      result.push(current);
      skipped = 0;
    }
    current.lines.push(line);
  });
  return result;
}
