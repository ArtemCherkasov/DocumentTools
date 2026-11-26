/**
 * block-edit.js — Inline text editing via contenteditable
 *
 * Double-click a text block → enable contenteditable.
 * For table blocks, double-click on a cell enters cell editing.
 * Respects the editable flag — locked blocks cannot be edited.
 * Uses delegated events on #pages-container.
 */

export class BlockEdit {

    constructor(model, pageView, selection) {
        this.model     = model;
        this.pageView  = pageView;
        this.selection = selection;

        this._bind();
    }

    _bind() {
        const $container = this.pageView.getContainer();

        // Double-click on a block → start editing (text blocks only)
        $container.on('dblclick', '.block', (e) => {
            const id = $(e.currentTarget).data('block-id');
            const block = this.model.getBlock(id);
            if (!block) return;
            if (block.editable === false) return; // locked
            if (block.type === 'image') return;
            if (block.type === 'table') return; // handled by cell dblclick
            this.startEditing(id);
        });

        // Double-click on a table cell → start cell editing
        $container.on('dblclick', '.block-table-cell', (e) => {
            e.stopPropagation();
            const $cell = $(e.currentTarget);
            const $block = $cell.closest('.block');
            const id = $block.data('block-id');
            const block = this.model.getBlock(id);
            if (!block || block.editable === false) return;
            const row = $cell.data('row');
            const col = $cell.data('col');
            this._startCellEditing(id, row, col, $cell);
        });

        // Blur on text block → stop editing and save
        $container.on('blur', '.block.editing', (e) => {
            const id = $(e.currentTarget).data('block-id');
            this.stopEditing(id);
        });

        // Blur on table cell → stop cell editing and save
        $container.on('blur', '.block-table-cell.editing', (e) => {
            const $cell = $(e.currentTarget);
            const $block = $cell.closest('.block');
            const id = $block.data('block-id');
            const row = $cell.data('row');
            const col = $cell.data('col');
            this._stopCellEditing(id, row, col, $cell);
        });

        // Keydown inside editing block
        $container.on('keydown', '.block.editing', (e) => {
            if (e.key === 'Escape') {
                e.preventDefault();
                const id = $(e.currentTarget).data('block-id');
                const block = this.model.getBlock(id);
                if (block) $(e.currentTarget).text(block.text || '');
                $(e.currentTarget).blur();
            }
        });

        // Keydown inside editing cell
        $container.on('keydown', '.block-table-cell.editing', (e) => {
            if (e.key === 'Escape') {
                e.preventDefault();
                $(e.currentTarget).blur();
            }
        });
    }

    startEditing(id) {
        const block = this.model.getBlock(id);
        if (!block) return;

        this.selection.select(id);
        this.pageView.setEditing(id, true);

        const $el = this.pageView.getBlockEl(id);
        $el.attr('contenteditable', 'true')
           .addClass('editing')
           .text(block.text || '');

        $el.focus();
        const el = $el[0];
        const range = document.createRange();
        range.selectNodeContents(el);
        range.collapse(false);
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);

        this.pageView.renderBlock(id);
    }

    stopEditing(id) {
        const $el = this.pageView.getBlockEl(id);
        if (!$el.length) return;
        const text = $el[0].innerText;

        $el.removeAttr('contenteditable')
           .removeClass('editing');

        this.pageView.setEditing(id, false);
        this.model.updateBlock(id, { text });
        this.pageView.renderBlock(id);
    }

    _startCellEditing(blockId, row, col, $cell) {
        const block = this.model.getBlock(blockId);
        if (!block) return;

        const idx = row * block.cols + col;
        const cell = block.cells[idx] || { text: '', style: {} };

        this.selection.select(blockId);
        $cell.attr('contenteditable', 'true')
             .addClass('editing')
             .text(cell.text || '');

        $cell.focus();
        const el = $cell[0];
        const range = document.createRange();
        range.selectNodeContents(el);
        range.collapse(false);
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
    }

    _stopCellEditing(blockId, row, col, $cell) {
        const text = $cell[0].innerText;
        $cell.removeAttr('contenteditable')
             .removeClass('editing');
        this.model.updateCell(blockId, row, col, { text });
        this.pageView.renderBlock(blockId);
    }

    isEditing(id) {
        return this.pageView.isEditing(id);
    }
}
