/* PDF to Word Converter — upload a PDF, preview it, convert to DOCX via backend */
(function () {
    'use strict';

    var uploadPdfBtn, saveWordBtn, pdfEmbed, pdfEmpty;
    var pdfFile = null;
    var currentUrl = null;
    var fileInput = null;
    var downloadForm = null;
    var downloadFrame = null;

    document.addEventListener('DOMContentLoaded', function () {
        uploadPdfBtn = document.getElementById('uploadPdfBtn');
        saveWordBtn  = document.getElementById('saveWordBtn');
        pdfEmbed     = document.getElementById('pdfEmbed');
        pdfEmpty     = document.getElementById('pdfEmpty');

        /* Hidden iframe receives the response so the page itself never navigates. */
        downloadFrame = document.createElement('iframe');
        downloadFrame.name = 'pdfToWordDownloadFrame';
        downloadFrame.style.display = 'none';
        document.body.appendChild(downloadFrame);

        /* Hidden form posts the selected PDF straight to the converter endpoint.
           The server answers with Content-Disposition: attachment, so the browser
           downloads the DOCX instead of redirecting the tab to a blob: URL. */
        downloadForm = document.createElement('form');
        downloadForm.method = 'POST';
        downloadForm.action = '/api/documents/pdf-to-word';
        downloadForm.enctype = 'multipart/form-data';
        downloadForm.target = downloadFrame.name;
        downloadForm.style.display = 'none';
        document.body.appendChild(downloadForm);

        fileInput = document.createElement('input');
        fileInput.type = 'file';
        fileInput.name = 'file';
        fileInput.accept = 'application/pdf';
        downloadForm.appendChild(fileInput);

        uploadPdfBtn.addEventListener('click', function () { fileInput.click(); });
        fileInput.addEventListener('change', onFileSelected);
        saveWordBtn.addEventListener('click', onSaveWord);
    });

    /* ---------- Upload PDF ---------- */

    function onFileSelected(e) {
        var file = e.target.files[0];
        if (!file) return;

        if (currentUrl) URL.revokeObjectURL(currentUrl);

        pdfFile = file;
        currentUrl = URL.createObjectURL(file);

        pdfEmbed.src = currentUrl;
        pdfEmbed.removeAttribute('hidden');
        pdfEmpty.setAttribute('hidden', '');
        saveWordBtn.disabled = false;
    }

    /* ---------- Save Word (convert + download) ---------- */

    function onSaveWord() {
        if (!pdfFile) return;

        saveWordBtn.disabled = true;
        var labelEl = saveWordBtn.querySelector('.tool-label');
        var originalLabel = labelEl.textContent;
        labelEl.textContent = '…';

        var restored = false;
        function restore() {
            if (restored) return;
            restored = true;
            saveWordBtn.disabled = false;
            labelEl.textContent = originalLabel;
        }

        downloadFrame.onload = restore;
        downloadForm.submit();
        /* Browsers may skip the iframe load event for attachment responses. */
        setTimeout(restore, 5000);
    }
})();
