/**
 * block-drag.js — Block drag (move) handler
 *
 * Uses jQuery event delegation on #page.  When the user mousedowns on a
 * block (but not on a resize handle and not while editing), the block
 * becomes draggable.  Mouse position deltas are applied to x/y and clamped
 * to page bounds.
 */

import { PAGE_WIDTH, PAGE_HEIGHT } from './constants.js';

export class BlockDrag {

    /**
     * @param {DocumentModel} model
     * @param {PageView}      pageView
     * @param {SelectionManager} selection
     * @param {DistanceIndicators} indicators
     */
    constructor(model, pageView, selection, indicators) {
        this.model    = model;
        this.pageView = pageView;
        this.selection = selection;
        this.indicators = indicators;

        /** @type {Object|null} drag state */
        this._drag = null;

        this._bind();
    }

    /**
     * Wire jQuery event handlers.
     * @private
     */
    _bind() {
        const $page = this.pageView.getPage();

        // Start drag on mousedown on a block (not on a handle, not while editing)
        $page.on('mousedown', '.block', (e) => {
            if ($(e.target).hasClass('resize-handle')) return; // let resize handler deal with it

            const id = $(e.currentTarget).data('block-id');
            const block = this.model.getBlock(id);
            if (!block) return;
            if (this.pageView.isEditing(id)) return; // no drag while editing

            // Select the block
            this.selection.select(id);

            this._drag = {
                id,
                startX: e.clientX,
                startY: e.clientY,
                origX:  block.x,
                origY:  block.y
            };

            e.preventDefault(); // prevent text selection
        });

        // Mousemove — update block position
        $(document).on('mousemove', (e) => {
            if (!this._drag) return;

            const block = this.model.getBlock(this._drag.id);
            if (!block) { this._drag = null; return; }

            const dx = e.clientX - this._drag.startX;
            const dy = e.clientY - this._drag.startY;

            let newX = this._drag.origX + dx;
            let newY = this._drag.origY + dy;

            // Clamp to page bounds
            newX = Math.max(0, Math.min(newX, PAGE_WIDTH  - block.width));
            newY = Math.max(0, Math.min(newY, PAGE_HEIGHT - block.height));

            this.model.updateBlock(this._drag.id, { x: newX, y: newY });
            this.pageView.renderBlock(this._drag.id);
            this.indicators.show(this.model.getBlock(this._drag.id));
        });

        // Mouseup — end drag
        $(document).on('mouseup', () => {
            this._drag = null;
        });
    }
}
