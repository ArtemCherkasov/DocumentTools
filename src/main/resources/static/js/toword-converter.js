/* PDF to Word Converter — upload a PDF, preview it, convert to DOCX via backend */
(function () {
    'use strict';

    var uploadPdfBtn, saveWordBtn, pdfEmbed, pdfEmpty;
    var pdfFile = null;
    var currentUrl = null;
    var fileInput = null;

    document.addEventListener('DOMContentLoaded', function () {
        uploadPdfBtn = document.getElementById('uploadPdfBtn');
        saveWordBtn  = document.getElementById('saveWordBtn');
        pdfEmbed     = document.getElementById('pdfEmbed');
        pdfEmpty     = document.getElementById('pdfEmpty');

        /* Hidden file input for PDF upload */
        fileInput = document.createElement('input');
        fileInput.type = 'file';
        fileInput.accept = 'application/pdf';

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

        /* Reset so the same file can be re-selected later */
        fileInput.value = '';
    }

    /* ---------- Save Word (convert + download) ---------- */

    function onSaveWord() {
        if (!pdfFile) return;

        saveWordBtn.disabled = true;
        var labelEl = saveWordBtn.querySelector('.tool-label');
        var originalLabel = labelEl.textContent;
        labelEl.textContent = '…';

        var formData = new FormData();
        formData.append('file', pdfFile);

        fetch('/api/documents/pdf-to-word', { method: 'POST', body: formData })
            .then(function (res) {
                if (!res.ok) throw new Error('Conversion failed');
                return res.arrayBuffer();
            })
            .then(function (buf) {
                var blob = new Blob([buf], {
                    type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
                });
                var url = URL.createObjectURL(blob);
                var a = document.createElement('a');
                a.href = url;
                a.download = 'converted.docx';
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
                URL.revokeObjectURL(url);
            })
            .catch(function (err) {
                console.error('PDF to Word error:', err);
                pdfEmpty.textContent = 'Ошибка конвертации PDF в Word.';
                pdfEmpty.removeAttribute('hidden');
            })
            .finally(function () {
                saveWordBtn.disabled = false;
                labelEl.textContent = originalLabel;
            });
    }
})();
