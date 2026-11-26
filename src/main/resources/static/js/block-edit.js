/**
 * block-edit.js — Inline text editing via contenteditable
 *
 * Double-click a block → enable contenteditable, focus, place cursor at end.
 * Blur or Enter (without Shift) → save text to model, disable contenteditable.
 * While editing, drag and resize are disabled and handles are hidden.
 */

export class BlockEdit {

    /**
     * @param {DocumentModel}    model
     * @param {PageView}         pageView
     * @param {SelectionManager} selection
     */
    constructor(model, pageView, selection) {
        this.model     = model;
        this.pageView  = pageView;
        this.selection = selection;

        this._bind();
    }

    /**
     * Wire jQuery event handlers.
     * @private
     */
    _bind() {
        const $page = this.pageView.getPage();

        // Double-click → start editing (text blocks only)
        $page.on('dblclick', '.block', (e) => {
            const id = $(e.currentTarget).data('block-id');
            const block = this.model.getBlock(id);
            if (!block || block.type === 'image') return;
            this.startEditing(id);
        });

        // Blur → stop editing and save
        $page.on('blur', '.block.editing', (e) => {
            const id = $(e.currentTarget).data('block-id');
            this.stopEditing(id);
        });

        // Keydown inside editing block
        $page.on('keydown', '.block.editing', (e) => {
            // Enter → insert newline (default contenteditable behaviour)
            // Escape → cancel (restore original) and blur
            if (e.key === 'Escape') {
                e.preventDefault();
                const id = $(e.currentTarget).data('block-id');
                const block = this.model.getBlock(id);
                if (block) $(e.currentTarget).text(block.text || '');
                $(e.currentTarget).blur();
            }
        });
    }

    /**
     * Start inline text editing for a block.
     * @param {number} id
     */
    startEditing(id) {
        const block = this.model.getBlock(id);
        if (!block) return;

        this.selection.select(id);
        this.pageView.setEditing(id, true);

        const $el = this.pageView.getRenderer().getBlockEl(id);
        $el.attr('contenteditable', 'true')
           .addClass('editing')
           .text(block.text || '');

        // Focus and place cursor at end
        $el.focus();
        const el = $el[0];
        const range = document.createRange();
        range.selectNodeContents(el);
        range.collapse(false); // move to end
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);

        this.pageView.renderBlock(id);
    }

    /**
     * Stop editing and save text to the model.
     * @param {number} id
     */
    stopEditing(id) {
        const $el = this.pageView.getRenderer().getBlockEl(id);
        // Use innerText to preserve line breaks from contenteditable
        const text = $el[0].innerText;

        $el.removeAttr('contenteditable')
           .removeClass('editing');

        this.pageView.setEditing(id, false);
        this.model.updateBlock(id, { text });
        this.pageView.renderBlock(id);
    }

    /**
     * Check if a block is currently being edited.
     * @param   {number} id
     * @returns {boolean}
     */
    isEditing(id) {
        return this.pageView.isEditing(id);
    }
}
