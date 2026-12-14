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

        /** @type {{blockId:number,row:number,col:number}|null} Tab-navigation target */
        this._pendingNext = null;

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

            // Commit any other cell that is currently being edited
            const $other = $block.find('.block-table-cell.editing');
            if ($other.length) $other.blur();

            this._startCellEditing(id, $cell.data('row'), $cell.data('col'));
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
            this._stopCellEditing(
                $block.data('block-id'),
                $cell.data('row'),
                $cell.data('col'),
                $cell,
                $cell.data('cancelEdit') === true
            );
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

        // Keydown inside editing cell: Enter commits, Escape cancels, Tab moves
        $container.on('keydown', '.block-table-cell.editing', (e) => {
            const $cell = $(e.currentTarget);

            if (e.key === 'Escape') {
                e.preventDefault();
                $cell.data('cancelEdit', true).blur();
                return;
            }

            if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                $cell.blur();
                return;
            }

            if (e.key === 'Tab') {
                e.preventDefault();
                const $block = $cell.closest('.block');
                const blockId = $block.data('block-id');
                const block = this.model.getBlock(blockId);
                if (!block) { $cell.blur(); return; }

                let nextRow = $cell.data('row');
                let nextCol = $cell.data('col') + (e.shiftKey ? -1 : 1);
                if (nextCol >= block.cols) { nextRow++; nextCol = 0; }
                if (nextCol < 0)          { nextRow--; nextCol = block.cols - 1; }

                if (nextRow >= 0 && nextRow < block.rows) {
                    this._pendingNext = { blockId, row: nextRow, col: nextCol };
                }
                $cell.blur();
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

    _startCellEditing(blockId, row, col) {
        const block = this.model.getBlock(blockId);
        if (!block || block.type !== 'table') return;

        // Mark the block as editing first, so render passes keep the cell DOM alive
        this.pageView.setEditing(blockId, true);
        if (this.model.selectedId !== blockId) this.selection.select(blockId);

        // The selection change may have rebuilt the DOM — query the cell fresh
        const $cell = this.pageView.getBlockEl(blockId)
            .find(`.block-table-cell[data-row="${row}"][data-col="${col}"]`);
        if (!$cell.length) { this.pageView.setEditing(blockId, false); return; }
        if ($cell.hasClass('editing')) return;

        const idx = row * block.cols + col;
        const cell = block.cells[idx] || { text: '', style: {} };

        $cell.attr('contenteditable', 'true')
             .addClass('editing')
             .data('originalText', cell.text || '')
             .data('cancelEdit', false)
             .text(cell.text || '');

        this.pageView.renderBlock(blockId);

        // Focus and place the caret at the end of the cell text
        $cell.focus();
        const el = $cell[0];
        const range = document.createRange();
        range.selectNodeContents(el);
        range.collapse(false);
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
    }

    _stopCellEditing(blockId, row, col, $cell, cancel = false) {
        if (!$cell.hasClass('editing')) return;

        const text = $cell[0].innerText;
        const original = $cell.data('originalText');

        $cell.removeAttr('contenteditable')
             .removeClass('editing')
             .removeData('cancelEdit');

        this.pageView.setEditing(blockId, false);

        if (cancel) {
            $cell.text(original || '');
        } else {
            this.model.updateCell(blockId, row, col, { text });
        }

        // Re-render to refresh handles and normalise the committed content
        this.pageView.renderBlock(blockId);

        // Continue a queued Tab navigation
        const next = this._pendingNext;
        this._pendingNext = null;
        if (next && next.blockId === blockId) {
            setTimeout(() => this._startCellEditing(blockId, next.row, next.col), 0);
        }
    }

    isEditing(id) {
        return this.pageView.isEditing(id);
    }
}
