/**
 * json-tools.js — JSON formatter page logic
 *
 * Actions: Beautify, Minify, Unescape, Escape
 */
(function () {
    'use strict';

    var output, saveBtn;

    document.addEventListener('DOMContentLoaded', function () {
        output  = document.getElementById('output');
        saveBtn = document.getElementById('saveBtn');

        document.getElementById('beautifyBtn').addEventListener('click', beautify);
        document.getElementById('minifyBtn').addEventListener('click', minify);
        document.getElementById('unescapeBtn').addEventListener('click', unescape);
        document.getElementById('escapeBtn').addEventListener('click', escape);

        output.addEventListener('input', updateSaveState);
        saveBtn.addEventListener('click', onSave);
        updateSaveState();
    });

    function cleanSource() {
        return output.value.replace(/^\uFEFF/, '');
    }

    function beautify() {
        var text = cleanSource();
        if (!text.trim()) return;
        try {
            JSON.parse(text);
            output.value = formatJson(text, '  ');
        } catch (e) {
            alert('Невалидный JSON: ' + e.message);
        }
        updateSaveState();
    }

    function minify() {
        var text = cleanSource();
        if (!text.trim()) return;
        try {
            JSON.parse(text);
            output.value = formatJson(text, '');
        } catch (e) {
            alert('Невалидный JSON: ' + e.message);
        }
        updateSaveState();
    }

    /**
     * Formats JSON text token-by-token so that duplicate keys, big numbers
     * and escape sequences in strings are preserved verbatim.
     * JSON.parse is only used for validation by the callers.
     */
    function formatJson(text, indentUnit) {
        var result = '';
        var depth = 0;
        var i = 0;
        var len = text.length;
        var pretty = indentUnit.length > 0;
        var newline = pretty ? '\n' : '';
        var space = pretty ? ' ' : '';

        function currentIndent() {
            var s = '';
            for (var k = 0; k < depth; k++) s += indentUnit;
            return s;
        }

        while (i < len) {
            var ch = text.charAt(i);

            if (ch === '"') {
                var start = i;
                i++;
                while (i < len) {
                    var c = text.charAt(i);
                    if (c === '\\') {
                        i += 2;
                        continue;
                    }
                    i++;
                    if (c === '"') break;
                }
                result += text.slice(start, i);
                continue;
            }

            if (ch === ' ' || ch === '\t' || ch === '\n' || ch === '\r') {
                i++;
                continue;
            }

            if (ch === '{' || ch === '[') {
                var close = ch === '{' ? '}' : ']';
                var j = i + 1;
                while (j < len && /\s/.test(text.charAt(j))) j++;
                if (text.charAt(j) === close) {
                    result += ch + close;
                    i = j + 1;
                    continue;
                }
                result += ch + newline;
                depth++;
                result += currentIndent();
                i++;
                continue;
            }

            if (ch === '}' || ch === ']') {
                depth--;
                result += newline + currentIndent() + ch;
                i++;
                continue;
            }

            if (ch === ',') {
                result += ',' + newline + currentIndent();
                i++;
                continue;
            }

            if (ch === ':') {
                result += ':' + space;
                i++;
                continue;
            }

            var litStart = i;
            while (i < len) {
                var lc = text.charAt(i);
                if (lc === ',' || lc === '}' || lc === ']' || lc === ':' ||
                    lc === ' ' || lc === '\t' || lc === '\n' || lc === '\r') break;
                i++;
            }
            result += text.slice(litStart, i);
        }
        return result;
    }

    function unescape() {
        var text = cleanSource().trim();
        if (!text) return;
        var first = text.charAt(0);
        var last = text.charAt(text.length - 1);
        if (text.length >= 2 && (first === '"' || first === "'") && first === last) {
            text = text.slice(1, -1);
        }
        output.value = decodeEscapes(text);
        updateSaveState();
    }

    function decodeEscapes(text) {
        return text.replace(/\\(u[0-9a-fA-F]{4}|[\s\S])/g, function (match, seq) {
            if (seq.charAt(0) === 'u') {
                return String.fromCharCode(parseInt(seq.slice(1), 16));
            }
            switch (seq) {
                case '"': return '"';
                case "'": return "'";
                case '/': return '/';
                case '\\': return '\\';
                case 'b': return '\b';
                case 'f': return '\f';
                case 'n': return '\n';
                case 'r': return '\r';
                case 't': return '\t';
                default: return match;
            }
        });
    }

    function escape() {
        var text = cleanSource();
        if (!text) return;
        output.value = JSON.stringify(text);
        updateSaveState();
    }

    function updateSaveState() {
        saveBtn.disabled = !output.value.trim();
    }

    function onSave() {
        var content = output.value;
        if (!content) return;
        var blob = new Blob([content], { type: 'application/json;charset=utf-8' });
        var url = URL.createObjectURL(blob);
        var a = document.createElement('a');
        a.href = url;
        a.download = 'document.json';
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
    }
})();
