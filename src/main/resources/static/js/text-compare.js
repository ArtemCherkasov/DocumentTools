/**
 * text-compare.js — Text Compare page logic
 *
 * Actions: Compare, Swap, Clear.
 * Line-level LCS diff shown side-by-side; paired changed lines get an
 * additional word-level diff highlight.
 */
(function () {
    'use strict';

    var MAX_LCS_CELLS = 2000000;

    var leftInput, rightInput, resultEl, statsEl;

    document.addEventListener('DOMContentLoaded', function () {
        leftInput  = document.getElementById('textLeft');
        rightInput = document.getElementById('textRight');
        resultEl   = document.getElementById('diffResult');
        statsEl    = document.getElementById('diffStats');

        document.getElementById('compareBtn').addEventListener('click', compare);
        document.getElementById('swapBtn').addEventListener('click', onSwap);
        document.getElementById('clearBtn').addEventListener('click', onClear);

        var timer = null;
        function scheduleCompare() {
            clearTimeout(timer);
            timer = setTimeout(compare, 150);
        }
        leftInput.addEventListener('input', scheduleCompare);
        rightInput.addEventListener('input', scheduleCompare);
    });

    function compare() {
        var leftText  = normalize(leftInput.value);
        var rightText = normalize(rightInput.value);

        if (!leftText && !rightText) {
            resultEl.innerHTML = '';
            var empty = document.createElement('div');
            empty.className = 'diff-empty';
            empty.textContent = 'Введите два текста, чтобы увидеть различия';
            resultEl.appendChild(empty);
            statsEl.textContent = '';
            return;
        }

        var leftLines  = leftText.split('\n');
        var rightLines = rightText.split('\n');
        var ops  = lcsOps(leftLines, rightLines);
        var rows = buildRows(ops);

        renderRows(rows, leftLines, rightLines);
        renderStats(rows);
    }

    function normalize(text) {
        if (!text) return '';
        return text.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
    }

    function onSwap() {
        var tmp = leftInput.value;
        leftInput.value = rightInput.value;
        rightInput.value = tmp;
        compare();
    }

    function onClear() {
        leftInput.value = '';
        rightInput.value = '';
        compare();
    }

    /* ----------------------------------------------------------------------
       Diff core
       ---------------------------------------------------------------------- */

    /**
     * Computes edit operations between two arrays of equal-comparable strings.
     * Returns ops of { type: 'eq' | 'del' | 'ins', ai, bi }.
     */
    function lcsOps(a, b) {
        var ops = [];
        var n = a.length, m = b.length;

        // Trim common prefix and suffix to keep the DP table small
        var start = 0;
        while (start < n && start < m && a[start] === b[start]) start++;

        var endA = n, endB = m;
        while (endA > start && endB > start && a[endA - 1] === b[endB - 1]) {
            endA--;
            endB--;
        }

        for (var p = 0; p < start; p++) {
            ops.push({ type: 'eq', ai: p, bi: p });
        }

        var midA = a.slice(start, endA);
        var midB = b.slice(start, endB);

        if (midA.length === 0) {
            for (var ib = 0; ib < midB.length; ib++) ops.push({ type: 'ins', bi: start + ib });
        } else if (midB.length === 0) {
            for (var id = 0; id < midA.length; id++) ops.push({ type: 'del', ai: start + id });
        } else if (midA.length * midB.length <= MAX_LCS_CELLS) {
            ops = ops.concat(lcsCore(midA, midB, start, start));
        } else {
            // Fallback for very large inputs: all deletions, then all insertions
            for (var fd = 0; fd < midA.length; fd++) ops.push({ type: 'del', ai: start + fd });
            for (var fi = 0; fi < midB.length; fi++) ops.push({ type: 'ins', bi: start + fi });
        }

        for (var s = 0; s < n - endA; s++) {
            ops.push({ type: 'eq', ai: endA + s, bi: endB + s });
        }
        return ops;
    }

    function lcsCore(A, B, offA, offB) {
        var n = A.length, m = B.length;
        var width = m + 1;
        var dp = new Int32Array((n + 1) * width);

        for (var i = n - 1; i >= 0; i--) {
            for (var j = m - 1; j >= 0; j--) {
                if (A[i] === B[j]) {
                    dp[i * width + j] = dp[(i + 1) * width + j + 1] + 1;
                } else {
                    var down = dp[(i + 1) * width + j];
                    var right = dp[i * width + j + 1];
                    dp[i * width + j] = down >= right ? down : right;
                }
            }
        }

        var ops = [];
        i = 0;
        j = 0;
        while (i < n && j < m) {
            if (A[i] === B[j]) {
                ops.push({ type: 'eq', ai: offA + i, bi: offB + j });
                i++;
                j++;
            } else if (dp[(i + 1) * width + j] >= dp[i * width + j + 1]) {
                ops.push({ type: 'del', ai: offA + i });
                i++;
            } else {
                ops.push({ type: 'ins', bi: offB + j });
                j++;
            }
        }
        while (i < n) { ops.push({ type: 'del', ai: offA + i }); i++; }
        while (j < m) { ops.push({ type: 'ins', bi: offB + j }); j++; }
        return ops;
    }

    /**
     * Groups line operations into display rows. Blocks of deletions and
     * insertions are paired into 'change' rows; the leftovers stay 'del'/'ins'.
     */
    function buildRows(ops) {
        var rows = [];
        var i = 0;
        while (i < ops.length) {
            if (ops[i].type === 'eq') {
                rows.push({ type: 'eq', a: ops[i].ai, b: ops[i].bi });
                i++;
                continue;
            }

            var dels = [], inss = [];
            while (i < ops.length && ops[i].type !== 'eq') {
                if (ops[i].type === 'del') dels.push(ops[i]);
                else inss.push(ops[i]);
                i++;
            }

            var pairs = Math.min(dels.length, inss.length);
            for (var k = 0; k < pairs; k++) {
                rows.push({ type: 'change', a: dels[k].ai, b: inss[k].bi });
            }
            for (k = pairs; k < dels.length; k++) {
                rows.push({ type: 'del', a: dels[k].ai });
            }
            for (k = pairs; k < inss.length; k++) {
                rows.push({ type: 'ins', b: inss[k].bi });
            }
        }
        return rows;
    }

    /* ----------------------------------------------------------------------
       Rendering
       ---------------------------------------------------------------------- */

    function renderRows(rows, leftLines, rightLines) {
        var table = document.createElement('table');
        table.className = 'diff-table';
        var tbody = document.createElement('tbody');

        rows.forEach(function (row) {
            var tr = document.createElement('tr');
            tr.className = 'diff-row diff-' + row.type;

            var hasLeft  = row.a !== undefined;
            var hasRight = row.b !== undefined;

            var leftLn = document.createElement('td');
            leftLn.className = 'diff-ln';
            leftLn.textContent = hasLeft ? String(row.a + 1) : '';

            var leftText = document.createElement('td');
            leftText.className = 'diff-text diff-text-left' + (hasLeft ? '' : ' diff-gap');

            var rightLn = document.createElement('td');
            rightLn.className = 'diff-ln';
            rightLn.textContent = hasRight ? String(row.b + 1) : '';

            var rightText = document.createElement('td');
            rightText.className = 'diff-text diff-text-right' + (hasRight ? '' : ' diff-gap');

            if (row.type === 'change') {
                var wd = wordDiff(leftLines[row.a], rightLines[row.b]);
                leftText.appendChild(wd.left);
                rightText.appendChild(wd.right);
            } else {
                if (hasLeft)  leftText.textContent = leftLines[row.a];
                if (hasRight) rightText.textContent = rightLines[row.b];
            }

            tr.appendChild(leftLn);
            tr.appendChild(leftText);
            tr.appendChild(rightLn);
            tr.appendChild(rightText);
            tbody.appendChild(tr);
        });

        table.appendChild(tbody);
        resultEl.innerHTML = '';
        resultEl.appendChild(table);
    }

    function renderStats(rows) {
        var added = 0, removed = 0;
        rows.forEach(function (row) {
            if (row.type === 'ins') { added++; }
            else if (row.type === 'del') { removed++; }
            else if (row.type === 'change') { added++; removed++; }
        });

        statsEl.innerHTML = '';
        if (added === 0 && removed === 0) {
            statsEl.textContent = 'Изменений нет';
            return;
        }
        var addSpan = document.createElement('span');
        addSpan.className = 'stat-add';
        addSpan.textContent = '+' + added;
        var delSpan = document.createElement('span');
        delSpan.className = 'stat-del';
        delSpan.textContent = '−' + removed;
        statsEl.appendChild(addSpan);
        statsEl.appendChild(document.createTextNode(' '));
        statsEl.appendChild(delSpan);
    }

    /* ----------------------------------------------------------------------
       Word-level diff for paired changed lines
       ---------------------------------------------------------------------- */

    function wordDiff(leftLine, rightLine) {
        var tokensA = tokenize(leftLine);
        var tokensB = tokenize(rightLine);
        var ops = lcsOps(tokensA, tokensB);

        var leftItems = [], rightItems = [];
        ops.forEach(function (op) {
            if (op.type === 'eq') {
                leftItems.push({ text: tokensA[op.ai], type: 'eq' });
                rightItems.push({ text: tokensB[op.bi], type: 'eq' });
            } else if (op.type === 'del') {
                leftItems.push({ text: tokensA[op.ai], type: 'del' });
            } else {
                rightItems.push({ text: tokensB[op.bi], type: 'ins' });
            }
        });

        return {
            left: buildTokenFragment(leftItems),
            right: buildTokenFragment(rightItems)
        };
    }

    function tokenize(text) {
        return text.split(/(\s+)/).filter(function (t) { return t !== ''; });
    }

    function buildTokenFragment(items) {
        var frag = document.createDocumentFragment();
        var i = 0;
        while (i < items.length) {
            var type = items[i].type;
            var text = '';
            while (i < items.length && items[i].type === type) {
                text += items[i].text;
                i++;
            }
            if (type === 'eq') {
                frag.appendChild(document.createTextNode(text));
            } else {
                var span = document.createElement('span');
                span.className = type === 'del' ? 'wd-del' : 'wd-ins';
                span.textContent = text;
                frag.appendChild(span);
            }
        }
        return frag;
    }
})();
