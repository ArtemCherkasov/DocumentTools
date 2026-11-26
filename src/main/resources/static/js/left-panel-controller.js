/**
 * left-panel-controller.js — Wires left sidebar tool buttons
 *
 * Buttons:
 *   "Новый документ" → modal with document templates
 *   "Текстовое поле" → creates a new text block
 *   "Таблица"       → shows table config dialog, creates table block
 *   "Рисунки"       → file picker, creates image block
 *   "Страницы"      → adds a new page
 *   "JSON"          → copies document JSON to clipboard
 *   "PDF"           → exports to PDF via server
 */

import { DEFAULT_BLOCK_X, DEFAULT_BLOCK_Y, DEFAULT_BLOCK_WIDTH, DEFAULT_BLOCK_HEIGHT, DEFAULT_TABLE_ROWS, DEFAULT_TABLE_COLS } from './constants.js';
import { serializeDocument, getSerializedJSON, copyJsonToClipboard } from './json-serializer.js';

export class LeftPanelController {

    /**
     * @param {jQuery}          $panel
     * @param {DocumentModel}   model
     * @param {PageView}        pageView
     * @param {SelectionManager} selection
     * @param {DistanceIndicators} indicators
     * @param {NewDocumentModal} newDocumentModal
     */
    constructor($panel, model, pageView, selection, indicators, newDocumentModal) {
        this.$panel           = $panel;
        this.model            = model;
        this.pageView         = pageView;
        this.selection        = selection;
        this.indicators       = indicators;
        this.newDocumentModal = newDocumentModal;

        this._bind();
    }

    _bind() {
        // New document
        this.$panel.find('#newDocumentBtn').on('click', () => {
            this.newDocumentModal.show();
        });

        // Insert text block
        this.$panel.find('#insertTextBlockBtn').on('click', () => {
            this._insertTextBlock();
        });

        // Insert table
        this.$panel.find('#insertTableBtn').on('click', () => {
            this._showTableConfigDialog();
        });

        // Insert image
        this.$panel.find('#insertImageBtn').on('click', () => {
            this._insertImageBlock();
        });

        // Insert page
        this.$panel.find('#insertPageBtn').on('click', () => {
            this._insertPage();
        });

        // Copy JSON to clipboard
        this.$panel.find('#copyJsonBtn').on('click', () => {
            this._copyJson();
        });

        // Export to PDF
        this.$panel.find('#exportPdfBtn').on('click', () => {
            this._exportPdf();
        });
    }

    /**
     * Insert a new text block at a sensible position.
     * @private
     */
    _insertTextBlock() {
        const count = this.model.blocks.filter(b => b.pageId === this.model.activePageId).length;
        const offset = count * 20;

        const block = this.model.addBlock({
            x:      DEFAULT_BLOCK_X + offset,
            y:      DEFAULT_BLOCK_Y + offset,
            width:  DEFAULT_BLOCK_WIDTH,
            height: DEFAULT_BLOCK_HEIGHT,
            text:   ''
        });

        this.pageView.renderAll();
        this.indicators.show(block);
    }

    /**
     * Show a table configuration dialog (rows × columns).
     * @private
     */
    _showTableConfigDialog() {
        const $overlay = $('<div>').addClass('modal-overlay');
        const $modal = $('<div>').addClass('modal table-config-modal');
        const $header = $('<div>').addClass('modal-header').text('Вставить таблицу');
        const $close = $('<div>').addClass('modal-close').text('×').on('click', () => $overlay.remove());
        $header.append($close);
        $modal.append($header);

        const $body = $('<div>').addClass('table-config-body');

        // Rows input
        const $rowsLabel = $('<label>').text('Строки:');
        const $rowsInput = $('<input>').attr('type', 'number').attr('min', '1').attr('max', '20').val(DEFAULT_TABLE_ROWS);
        $body.append($rowsLabel).append($rowsInput);

        // Cols input
        const $colsLabel = $('<label>').text('Столбцы:');
        const $colsInput = $('<input>').attr('type', 'number').attr('min', '1').attr('max', '20').val(DEFAULT_TABLE_COLS);
        $body.append($colsLabel).append($colsInput);

        // OK button
        const $okBtn = $('<button>').addClass('table-config-ok-btn').text('OK').on('click', () => {
            const rows = Math.max(1, parseInt($rowsInput.val(), 10) || DEFAULT_TABLE_ROWS);
            const cols = Math.max(1, parseInt($colsInput.val(), 10) || DEFAULT_TABLE_COLS);
            $overlay.remove();
            this._insertTable(rows, cols);
        });
        $body.append($okBtn);

        $modal.append($body);
        $overlay.append($modal);
        $('body').append($overlay);

        $overlay.on('click', (e) => {
            if (e.target === $overlay[0]) $overlay.remove();
        });
    }

    /**
     * Insert a table block with the given dimensions.
     * @private
     */
    _insertTable(rows, cols) {
        const count = this.model.blocks.filter(b => b.pageId === this.model.activePageId).length;
        const offset = count * 20;

        const block = this.model.addBlock({
            type:   'table',
            x:      DEFAULT_BLOCK_X + offset,
            y:      DEFAULT_BLOCK_Y + offset,
            width:  400,
            height: 200,
            rows,
            cols
        });

        this.pageView.renderAll();
        this.indicators.show(block);
    }

    /**
     * Insert a new page.
     * @private
     */
    _insertPage() {
        this.model.addPage();
        this.pageView.renderPages();
    }

    /**
     * Copy the document JSON to clipboard.
     * @private
     */
    _copyJson() {
        const $btn = this.$panel.find('#copyJsonBtn');
        copyJsonToClipboard(this.model).then((ok) => {
            this._showPlaceholderMessage($btn, ok ? 'JSON скопирован в буфер обмена' : 'Ошибка копирования');
        });
    }

    /**
     * Show a transient message near a button.
     * @private
     */
    _showPlaceholderMessage($btn, message) {
        const $msg = $('<div>')
            .text(message)
            .css({
                position: 'absolute',
                background: '#333',
                color: '#fff',
                padding: '4px 8px',
                borderRadius: '3px',
                fontSize: '12px',
                whiteSpace: 'nowrap',
                zIndex: 2000,
                pointerEvents: 'none'
            });

        const offset = $btn.offset();
        $msg.css({
            left: (offset.left + $btn.outerWidth() + 8) + 'px',
            top:  (offset.top + 4) + 'px'
        });

        $('body').append($msg);
        setTimeout(() => $msg.fadeOut(200, () => $msg.remove()), 1500);
    }

    /**
     * Insert an image block from a user-selected file.
     * @private
     */
    _insertImageBlock() {
        const $input = $('<input type="file" accept="image/*">').css('display', 'none');
        $('body').append($input);

        $input.on('change', () => {
            const file = $input[0].files[0];
            $input.remove();
            if (!file) return;

            const reader = new FileReader();
            reader.onload = (ev) => {
                const dataUrl = ev.target.result;

                const img = new Image();
                img.onload = () => {
                    const maxW = 400;
                    const maxH = 400;
                    let w = img.naturalWidth;
                    let h = img.naturalHeight;
                    const scale = Math.min(maxW / w, maxH / h, 1);
                    w = Math.round(w * scale);
                    h = Math.round(h * scale);

                    const count  = this.model.blocks.filter(b => b.pageId === this.model.activePageId).length;
                    const offset = count * 20;

                    const block = this.model.addBlock({
                        type:   'image',
                        src:    dataUrl,
                        x:      DEFAULT_BLOCK_X + offset,
                        y:      DEFAULT_BLOCK_Y + offset,
                        width:  w,
                        height: h
                    });

                    this.pageView.renderAll();
                    this.indicators.show(block);
                };
                img.src = dataUrl;
            };
            reader.readAsDataURL(file);
        });

        $input.trigger('click');
    }

    /**
     * Export the current document to PDF via the server.
     * @private
     */
    _exportPdf() {
        const doc = serializeDocument(this.model);

        $.ajax({
            url:         '/api/documents/pdf',
            type:        'POST',
            contentType: 'application/json',
            data:        JSON.stringify(doc),
            xhrFields:   { responseType: 'blob' },
            success: (blob) => {
                const url = URL.createObjectURL(blob);
                const $a = $('<a>')
                    .attr({ href: url, download: 'document.pdf' })
                    .css('display', 'none');
                $('body').append($a);
                $a[0].click();
                $a.remove();
                URL.revokeObjectURL(url);
            },
            error: () => {
                console.error('PDF export failed');
            }
        });
    }
}
