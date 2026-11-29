/* Base64 Converter — decode a base64-encoded PDF (extracted from quoted text) and preview/save it */
(function () {
    'use strict';

    var b64Input, decodeBtn, savePdfBtn, pdfEmbed, b64Empty;
    var currentBlob = null;
    var currentUrl = null;

    document.addEventListener('DOMContentLoaded', function () {
        b64Input  = document.getElementById('b64Input');
        decodeBtn = document.getElementById('decodeBtn');
        savePdfBtn = document.getElementById('savePdfBtn');
        pdfEmbed  = document.getElementById('pdfEmbed');
        b64Empty  = document.getElementById('b64Empty');

        decodeBtn.addEventListener('click', onDecode);
        savePdfBtn.addEventListener('click', onSavePdf);
    });

    /* ---------- Decode ---------- */

    function onDecode() {
        var text = b64Input.value;
        if (!text || !text.trim()) {
            showMessage('Вставьте текст, содержащий base64.');
            return;
        }

        var b64 = extractBase64(text);
        if (!b64) {
            showMessage('Не удалось найти base64 в кавычках.');
            return;
        }

        var bytes;
        try {
            bytes = base64ToBytes(b64);
        } catch (err) {
            console.error('Base64 decode error:', err);
            showMessage('Ошибка декодирования base64.');
            return;
        }

        // Basic PDF signature check
        if (bytes.length < 4 || bytes[0] !== 0x25 || bytes[1] !== 0x50 ||
            bytes[2] !== 0x44 || bytes[3] !== 0x46) {
            showMessage('Декодированные данные не являются PDF.');
            return;
        }

        if (currentUrl) URL.revokeObjectURL(currentUrl);

        currentBlob = new Blob([bytes], { type: 'application/pdf' });
        currentUrl = URL.createObjectURL(currentBlob);

        pdfEmbed.src = currentUrl;
        pdfEmbed.removeAttribute('hidden');
        b64Empty.setAttribute('hidden', '');
        savePdfBtn.disabled = false;
    }

    /* ---------- Save PDF (download, like pdf.html export) ---------- */

    function onSavePdf() {
        if (!currentBlob) return;
        var url = URL.createObjectURL(currentBlob);
        var a = document.createElement('a');
        a.href = url;
        a.download = 'document.pdf';
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
    }

    /* ---------- Base64 extraction from quoted text ---------- */

    /**
     * Extracts a base64 string from arbitrary text. The base64 is expected to be
     * wrapped in single or double quotes among other text. Falls back to the whole
     * trimmed text if it is itself valid base64. Returns the cleaned base64 or null.
     */
    function extractBase64(text) {
        var candidates = [];
        var m;

        // Double-quoted segments
        var reDouble = /"([^"]*)"/g;
        while ((m = reDouble.exec(text)) !== null) candidates.push(m[1]);

        // Single-quoted segments
        var reSingle = /'([^']*)'/g;
        while ((m = reSingle.exec(text)) !== null) candidates.push(m[1]);

        // Whole text as a last candidate
        candidates.push(text);

        var best = null;
        for (var i = 0; i < candidates.length; i++) {
            var clean = candidates[i].replace(/\s/g, '');
            if (isValidBase64(clean) && (best === null || clean.length > best.length)) {
                best = clean;
            }
        }
        return best;
    }

    function isValidBase64(s) {
        if (!s || s.length < 4 || s.length % 4 !== 0) return false;
        return /^[A-Za-z0-9+/]+={0,2}$/.test(s);
    }

    /* ---------- Base64 → bytes ---------- */

    function base64ToBytes(b64) {
        var binary = atob(b64);
        var len = binary.length;
        var bytes = new Uint8Array(len);
        for (var i = 0; i < len; i++) {
            bytes[i] = binary.charCodeAt(i);
        }
        return bytes;
    }

    /* ---------- UI helpers ---------- */

    function showMessage(msg) {
        b64Empty.textContent = msg;
        b64Empty.removeAttribute('hidden');
        pdfEmbed.setAttribute('hidden', '');
        savePdfBtn.disabled = true;
    }
})();
