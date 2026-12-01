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
    });

    function beautify() {
        try {
            var parsed = JSON.parse(output.value);
            output.value = JSON.stringify(parsed, null, 2);
        } catch (e) {
            alert('Невалидный JSON: ' + e.message);
        }
        updateSaveState();
    }

    function minify() {
        try {
            var parsed = JSON.parse(output.value);
            output.value = JSON.stringify(parsed);
        } catch (e) {
            alert('Невалидный JSON: ' + e.message);
        }
        updateSaveState();
    }

    function unescape() {
        var text = output.value.trim();
        if ((text.startsWith('"') && text.endsWith('"')) ||
            (text.startsWith("'") && text.endsWith("'"))) {
            var inner = text.slice(1, -1);
            output.value = inner.replace(/\\(.)/g, function (_, ch) {
                switch (ch) {
                    case '"': return '"';
                    case "'": return "'";
                    case 'n': return '\n';
                    case 't': return '\t';
                    case '\\': return '\\';
                    default: return '\\' + ch;
                }
            });
        }
        updateSaveState();
    }

    function escape() {
        var text = output.value;
        output.value = '"' + text
            .replace(/\\/g, '\\\\')
            .replace(/"/g, '\\"')
            .replace(/\n/g, '\\n')
            .replace(/\t/g, '\\t') + '"';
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
