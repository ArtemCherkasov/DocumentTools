/**
 * new-document-modal.js — "New Document" modal dialog
 *
 * Opens a modal sized 1/3 of screen width and height. Displays document
 * type icons starting from top-left: "Пустой документ" (Empty Document)
 * followed by standard documents loaded from the server.
 */

export class NewDocumentModal {

    /**
     * @param {DocumentModel} model
     * @param {PageView}      pageView
     */
    constructor(model, pageView) {
        this.model     = model;
        this.pageView  = pageView;
        this._$overlay = null;
    }

    /**
     * Show the modal.
     */
    show() {
        this._createOverlay();
        this._fetchStandardDocuments();
    }

    /**
     * Create the modal overlay and container.
     * @private
     */
    _createOverlay() {
        const winW = $(window).width();
        const winH = $(window).height();
        const modalW = Math.round(winW / 3);
        const modalH = Math.round(winH / 3);

        this._$overlay = $('<div>').addClass('modal-overlay');

        const $modal = $('<div>').addClass('modal').css({
            width:  modalW + 'px',
            height: modalH + 'px'
        });

        // Header
        const $header = $('<div>').addClass('modal-header').text('Новый документ');
        const $close = $('<div>').addClass('modal-close').text('×').on('click', () => this.hide());
        $header.append($close);
        $modal.append($header);

        // Grid container for document types
        const $grid = $('<div>').addClass('modal-grid');
        $modal.append($grid);

        // Add "Empty Document" as first item
        this._addGridItem($grid, '📄', 'Пустой документ', () => {
            this._createEmptyDocument();
        });

        // Loading indicator
        const $loading = $('<div>').addClass('modal-loading').text('Загрузка...');
        $grid.append($loading);

        this._$overlay.append($modal);
        $('body').append(this._$overlay);

        // Close on overlay click
        this._$overlay.on('click', (e) => {
            if (e.target === this._$overlay[0]) this.hide();
        });
    }

    /**
     * Fetch standard documents from the server.
     * @private
     */
    _fetchStandardDocuments() {
        $.getJSON('/api/standard-documents').done((docs) => {
            const $grid = this._$overlay.find('.modal-grid');
            $grid.find('.modal-loading').remove();

            docs.forEach(doc => {
                this._addGridItem($grid, '📋', doc.name || doc.filename, () => {
                    this._loadStandardDocument(doc.filename);
                });
            });
        }).fail(() => {
            const $grid = this._$overlay.find('.modal-grid');
            $grid.find('.modal-loading').remove();
        });
    }

    /**
     * Add a grid item (icon + label) to the modal.
     * @private
     */
    _addGridItem($grid, icon, label, onClick) {
        const $item = $('<div>').addClass('modal-item');
        const $icon = $('<div>').addClass('modal-item-icon').text(icon);
        const $label = $('<div>').addClass('modal-item-label').text(label);
        $item.append($icon).append($label);
        $item.on('click', () => {
            onClick();
            this.hide();
        });
        $grid.append($item);
    }

    /**
     * Create an empty document (reset model).
     * @private
     */
    _createEmptyDocument() {
        // Reset to initial state
        this.model.blocks = [];
        this.model.pages = [{
            id: 1, width: 794, height: 1123, unit: 'px', orientation: 'portrait'
        }];
        this.model.activePageId = 1;
        this.model.nextPageId = 2;
        this.model.nextId = 1;
        this.model.selectedId = null;
        this.model._nextZIndex = 1;
        this.model.name = '';
        this.model.version = '2.0';
        this.model.clearHistory();
        this.model._emit('change', { type: 'load' });
        this.pageView.renderPages();
    }

    /**
     * Load a standard document from the server.
     * @private
     */
    _loadStandardDocument(filename) {
        $.getJSON('/api/standard-documents/' + filename).done((json) => {
            this.model.fromJSON(json);
            this.pageView.renderPages();
        }).fail(() => {
            console.error('Failed to load standard document:', filename);
        });
    }

    /**
     * Hide and remove the modal.
     */
    hide() {
        if (this._$overlay) {
            this._$overlay.remove();
            this._$overlay = null;
        }
    }
}
