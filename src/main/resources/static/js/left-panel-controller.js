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

import { DEFAULT_BLOCK_X, DEFAULT_BLOCK_Y, DEFAULT_BLOCK_WIDTH, DEFAULT_BLOCK_HEIGHT } from './constants.js';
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

        // Insert table — toggle the size picker
        this.$panel.find('#insertTableBtn').on('click', () => {
            this._showTablePicker();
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
     * Show (or close) the table size picker popover anchored to the toolbar button.
     * A 7×7 grid with hover selection; header shows "Таблица <cols>x<rows>".
     * @private
     */
    _showTablePicker() {
        const $btn = this.$panel.find('#insertTableBtn');

        if (this._$tablePicker) {
            this._closeTablePicker();
            return;
        }

        const GRID_ROWS = 7;
        const GRID_COLS = 7;
        const $picker = $('<div>').addClass('table-picker');
        const $header = $('<div>').addClass('table-picker-header').text('Таблица 1x1');
        const $grid   = $('<div>').addClass('table-picker-grid');
        const $cells  = [];

        const updateSelection = (rows, cols) => {
            $header.text(`Таблица ${cols}x${rows}`);
            for (let r = 0; r < GRID_ROWS; r++) {
                for (let c = 0; c < GRID_COLS; c++) {
                    $cells[r * GRID_COLS + c].toggleClass('active', r < rows && c < cols);
                }
            }
        };

        for (let r = 0; r < GRID_ROWS; r++) {
            for (let c = 0; c < GRID_COLS; c++) {
                const $cell = $('<div>')
                    .addClass('table-picker-cell')
                    .attr('data-row', r)
                    .attr('data-col', c);
                $cell.on('mouseenter', () => updateSelection(r + 1, c + 1));
                $cell.on('click', () => {
                    this._closeTablePicker();
                    this._insertTable(r + 1, c + 1);
                });
                $cells.push($cell);
                $grid.append($cell);
            }
        }

        $picker.append($header).append($grid);
        $('body').append($picker);
        updateSelection(1, 1);

        // Position next to the trigger button
        const rect = $btn[0].getBoundingClientRect();
        const pickerW = $picker.outerWidth();
        const pickerH = $picker.outerHeight();
        let left = rect.right - 12;
        let top  = rect.top + 8;
        if (left + pickerW > $(window).width() - 8) left = $(window).width() - pickerW - 8;
        if (top + pickerH > $(window).height() - 8) top = $(window).height() - pickerH - 8;
        $picker.css({ left: Math.max(8, left) + 'px', top: Math.max(8, top) + 'px' });

        this._$tablePicker = $picker;
        $btn.addClass('open');

        $(document).on('mousedown.tablePicker', (e) => {
            if ($(e.target).closest('.table-picker').length ||
                $(e.target).closest('#insertTableBtn').length) return;
            this._closeTablePicker();
        });
        $(document).on('keydown.tablePicker', (e) => {
            if (e.key === 'Escape') this._closeTablePicker();
        });
        $(window).on('resize.tablePicker', () => this._closeTablePicker());
    }

    /**
     * Close the table size picker and unbind its global listeners.
     * @private
     */
    _closeTablePicker() {
        if (this._$tablePicker) {
            this._$tablePicker.remove();
            this._$tablePicker = null;
        }
        this.$panel.find('#insertTableBtn').removeClass('open');
        $(document).off('.tablePicker');
        $(window).off('.tablePicker');
    }

    /**
     * Insert a table block with the given dimensions.
     * @private
     */
    _insertTable(rows, cols) {
        const count = this.model.blocks.filter(b => b.pageId === this.model.activePageId).length;
        const offset = count * 20;

        const page = this.model.getActivePage();
        const pageW = page ? page.width : 794;
        const width = Math.max(120, Math.min(cols * 110, pageW - DEFAULT_BLOCK_X - 20));
        const height = Math.max(60, rows * 34);

        const block = this.model.addBlock({
            type:   'table',
            x:      DEFAULT_BLOCK_X + offset,
            y:      DEFAULT_BLOCK_Y + offset,
            width,
            height,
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
