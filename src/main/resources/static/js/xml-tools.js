/**
 * xml-tools.js — XML formatter page logic
 *
 * Actions: Beautify, Minify
 */
(function () {
    'use strict';

    var output, saveBtn;

    document.addEventListener('DOMContentLoaded', function () {
        output  = document.getElementById('output');
        saveBtn = document.getElementById('saveBtn');

        document.getElementById('beautifyBtn').addEventListener('click', beautify);
        document.getElementById('minifyBtn').addEventListener('click', minify);

        output.addEventListener('input', updateSaveState);
        saveBtn.addEventListener('click', onSave);
    });

    function beautify() {
        var xml = output.value.trim();
        if (!xml) return;
        try {
            output.value = formatXml(xml);
        } catch (e) {
            alert('Ошибка форматирования: ' + e.message);
        }
        updateSaveState();
    }

    function formatXml(xml) {
        var formatted = '';
        var indent = '';
        var tab = '  ';

        xml = xml.replace(/>\s+</g, '><');
        var parts = xml.split(/(<[^>]+>)/g).filter(function (p) { return p.trim() !== ''; });

        for (var i = 0; i < parts.length; i++) {
            var part = parts[i];
            if (part.startsWith('</')) {
                indent = indent.slice(0, -tab.length);
                formatted += indent + part + '\n';
            } else if (part.startsWith('<') && !part.startsWith('<?') && !part.startsWith('<!--')) {
                if (part.endsWith('/>')) {
                    formatted += indent + part + '\n';
                } else {
                    formatted += indent + part + '\n';
                    if (i + 1 < parts.length && !parts[i + 1].startsWith('<')) {
                        formatted += indent + tab + parts[i + 1].trim() + '\n';
                        i++;
                    }
                    indent += tab;
                }
            } else if (part.startsWith('<?') || part.startsWith('<!--')) {
                formatted += indent + part + '\n';
            } else {
                formatted += indent + part.trim() + '\n';
            }
        }
        return formatted.trim();
    }

    function minify() {
        var xml = output.value.trim();
        if (!xml) return;
        output.value = xml.replace(/>\s+</g, '><').replace(/^\s+/, '').replace(/\s+$/, '');
        updateSaveState();
    }

    function updateSaveState() {
        saveBtn.disabled = !output.value.trim();
    }

    function onSave() {
        var content = output.value;
        if (!content) return;
        var blob = new Blob([content], { type: 'application/xml;charset=utf-8' });
        var url = URL.createObjectURL(blob);
        var a = document.createElement('a');
        a.href = url;
        a.download = 'document.xml';
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
    }
})();
