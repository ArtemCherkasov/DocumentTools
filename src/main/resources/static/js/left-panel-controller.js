/**
 * left-panel-controller.js — Wires left sidebar tool buttons
 *
 * "Текстовое поле" → creates a new text block in the document (functional).
 * "Таблица", "Рисунки", "Страницы" → placeholders (non-functional, future).
 */

import { DEFAULT_BLOCK_X, DEFAULT_BLOCK_Y, DEFAULT_BLOCK_WIDTH, DEFAULT_BLOCK_HEIGHT, PAGE_WIDTH, PAGE_HEIGHT } from './constants.js';
import { serializeDocument } from './json-serializer.js';

export class LeftPanelController {

    /**
     * @param {jQuery}          $panel    — jQuery-wrapped #left-panel element
     * @param {DocumentModel}   model
     * @param {PageView}        pageView
     * @param {SelectionManager} selection
     * @param {DistanceIndicators} indicators
     */
    constructor($panel, model, pageView, selection, indicators) {
        this.$panel     = $panel;
        this.model      = model;
        this.pageView   = pageView;
        this.selection  = selection;
        this.indicators = indicators;

        this._bind();
    }

    /**
     * Wire button click handlers.
     * @private
     */
    _bind() {
        // Insert text block (functional)
        this.$panel.find('#insertTextBlockBtn').on('click', () => {
            this._insertTextBlock();
        });

        // Insert image (functional)
        this.$panel.find('#insertImageBtn').on('click', () => {
            this._insertImageBlock();
        });

        // Export to PDF
        this.$panel.find('#exportPdfBtn').on('click', () => {
            this._exportPdf();
        });

        // Placeholders — show a brief tooltip-like message
        this.$panel.find('.tool-btn.placeholder').on('click', (e) => {
            const $btn = $(e.currentTarget);
            const label = $btn.find('.tool-label').text().trim();
            this._showPlaceholderMessage($btn, `"${label}" — скоро будет доступно`);
        });
    }

    /**
     * Insert a new text block at a sensible position.
     * Successive blocks are offset to avoid overlap.
     * @private
     */
    _insertTextBlock() {
        const count = this.model.blocks.length;
        const offset = count * 20;

        const block = this.model.addBlock({
            x:      DEFAULT_BLOCK_X + offset,
            y:      DEFAULT_BLOCK_Y + offset,
            width:  DEFAULT_BLOCK_WIDTH,
            height: DEFAULT_BLOCK_HEIGHT,
            text:   ''
        });

        // Render the new block (renderAll handles selection visuals)
        this.pageView.renderAll();
        this.indicators.show(block);
    }

    /**
     * Show a transient message near a placeholder button.
     * @param {jQuery} $btn
     * @param {string} message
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

                // Load image to get natural dimensions
                const img = new Image();
                img.onload = () => {
                    const maxW = 400;
                    const maxH = 400;
                    let w = img.naturalWidth;
                    let h = img.naturalHeight;
                    const scale = Math.min(maxW / w, maxH / h, 1);
                    w = Math.round(w * scale);
                    h = Math.round(h * scale);

                    const count  = this.model.blocks.length;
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
