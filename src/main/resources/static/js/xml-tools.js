/**
 * xml-tools.js — XML formatter page logic
 *
 * Actions: Beautify, Minify
 */
(function () {
    'use strict';

    var output, saveBtn;
    var INDENT = '  ';
    var XML_DECL_RE = /^\s*<\?xml[\s\S]*?\?>/;
    var DOCTYPE_RE = /<!DOCTYPE(?:[^>\[\]]|\[[\s\S]*?\])*>/i;

    document.addEventListener('DOMContentLoaded', function () {
        output  = document.getElementById('output');
        saveBtn = document.getElementById('saveBtn');

        document.getElementById('beautifyBtn').addEventListener('click', beautify);
        document.getElementById('minifyBtn').addEventListener('click', minify);

        output.addEventListener('input', updateSaveState);
        saveBtn.addEventListener('click', onSave);
        updateSaveState();
    });

    function beautify() {
        var xml = output.value.replace(/^\uFEFF/, '').trim();
        if (!xml) return;
        try {
            output.value = formatXml(xml, true);
        } catch (e) {
            alert('Ошибка форматирования: ' + e.message);
        }
        updateSaveState();
    }

    function minify() {
        var xml = output.value.replace(/^\uFEFF/, '').trim();
        if (!xml) return;
        try {
            output.value = formatXml(xml, false);
        } catch (e) {
            alert('Ошибка форматирования: ' + e.message);
        }
        updateSaveState();
    }

    function parseXml(xml) {
        var doc = new DOMParser().parseFromString(xml, 'application/xml');
        var root = doc.documentElement;
        if (root && root.nodeName === 'parsererror') {
            throw new Error(root.textContent.trim());
        }
        var errors = doc.getElementsByTagName('parsererror');
        if (errors.length) {
            throw new Error(errors[0].textContent.trim());
        }
        return doc;
    }

    function formatXml(xml, pretty) {
        var doc = parseXml(xml);
        var declMatch = xml.match(XML_DECL_RE);
        var dtMatch = xml.match(DOCTYPE_RE);
        var declaration = declMatch ? declMatch[0].trim() : '';
        var doctype = dtMatch ? dtMatch[0] : '';

        var body = [];
        var children = doc.childNodes;
        for (var i = 0; i < children.length; i++) {
            var child = children[i];
            if (child.nodeType === 10) continue; // DOCTYPE — taken from the source
            if (child.nodeType === 3 && !child.nodeValue.trim()) continue;
            body.push(pretty ? formatNode(child, 0) : compactNode(child));
        }

        var parts = [];
        if (declaration) parts.push(declaration);
        if (doctype) parts.push(doctype);

        if (pretty) {
            return parts.concat(body).join('\n').trim();
        }
        return parts.join('') + body.join('');
    }

    function formatNode(node, depth) {
        var indent = repeat(INDENT, depth);
        switch (node.nodeType) {
            case 1: return formatElement(node, depth);
            case 3: return indent + escapeText(node.nodeValue.trim());
            case 4: return indent + '<![CDATA[' + node.nodeValue + ']]>';
            case 7: return indent + formatPi(node);
            case 8: return indent + '<!--' + node.nodeValue + '-->';
            default: return indent + compactNode(node);
        }
    }

    function formatElement(el, depth) {
        var indent = repeat(INDENT, depth);
        var open = elementOpenTag(el);
        var children = el.childNodes;

        if (!children.length) {
            return indent + open.slice(0, -1) + '/>';
        }

        var hasElements = false;
        var hasText = false;
        for (var i = 0; i < children.length; i++) {
            var child = children[i];
            if (child.nodeType === 1) {
                hasElements = true;
            } else if (child.nodeType === 3) {
                // Only line-break whitespace is treated as pretty-printing;
                // a space between elements is significant in mixed content.
                if (child.nodeValue !== '' && !isLineBreakWhitespace(child.nodeValue)) {
                    hasText = true;
                }
            } else if (child.nodeType === 4) {
                hasText = true;
            }
        }

        // Mixed content (text along with elements) or text-only: keep inline
        if (!hasElements || hasText) {
            return indent + serializeInline(el);
        }

        var lines = [indent + open];
        for (var j = 0; j < children.length; j++) {
            var node = children[j];
            if (node.nodeType === 3 && (!node.nodeValue || isLineBreakWhitespace(node.nodeValue))) continue;
            lines.push(formatNode(node, depth + 1));
        }
        lines.push(indent + '</' + el.nodeName + '>');
        return lines.join('\n');
    }

    function serializeInline(el) {
        var open = elementOpenTag(el);
        if (!el.childNodes.length) {
            return open.slice(0, -1) + '/>';
        }
        var inner = '';
        for (var i = 0; i < el.childNodes.length; i++) {
            inner += serializeInlineNode(el.childNodes[i]);
        }
        return open + inner + '</' + el.nodeName + '>';
    }

    function serializeInlineNode(node) {
        switch (node.nodeType) {
            case 1: return serializeInline(node);
            case 3: return escapeText(node.nodeValue);
            case 4: return '<![CDATA[' + node.nodeValue + ']]>';
            case 7: return formatPi(node);
            case 8: return '<!--' + node.nodeValue + '-->';
            default: return '';
        }
    }

    function compactNode(node) {
        switch (node.nodeType) {
            case 1: return compactElement(node);
            case 3: return escapeText(node.nodeValue);
            case 4: return '<![CDATA[' + node.nodeValue + ']]>';
            case 7: return formatPi(node);
            case 8: return '<!--' + node.nodeValue + '-->';
            default: return '';
        }
    }

    function compactElement(el) {
        var open = elementOpenTag(el);
        var inner = '';
        for (var i = 0; i < el.childNodes.length; i++) {
            var child = el.childNodes[i];
            // Keep single spaces (significant in mixed content),
            // drop only pretty-printing whitespace that contains line breaks.
            if (child.nodeType === 3 && isLineBreakWhitespace(child.nodeValue)) continue;
            inner += compactNode(child);
        }
        if (!inner) {
            return open.slice(0, -1) + '/>';
        }
        return open + inner + '</' + el.nodeName + '>';
    }

    function isLineBreakWhitespace(text) {
        return /^[ \t\r\n]*$/.test(text) && /[\r\n]/.test(text);
    }

    function elementOpenTag(el) {
        var s = '<' + el.nodeName;
        var attrs = el.attributes;
        for (var i = 0; i < attrs.length; i++) {
            s += ' ' + attrs[i].name + '="' + escapeAttr(attrs[i].value) + '"';
        }
        return s + '>';
    }

    function formatPi(node) {
        return node.data ? '<?' + node.target + ' ' + node.data + '?>' : '<?' + node.target + '?>';
    }

    function escapeText(text) {
        return text
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;');
    }

    function escapeAttr(text) {
        return text
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/\t/g, '&#9;')
            .replace(/\n/g, '&#10;')
            .replace(/\r/g, '&#13;');
    }

    function repeat(str, count) {
        var out = '';
        for (var i = 0; i < count; i++) out += str;
        return out;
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
