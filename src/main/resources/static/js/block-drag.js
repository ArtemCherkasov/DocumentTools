/**
 * block-drag.js — Block drag (move) handler
 *
 * Uses jQuery event delegation on #pages-container. Supports cross-page
 * dragging — when the block's top-left corner moves over a different page,
 * the block's pageId is updated and coordinates recalculated.
 * Respects the editable flag — locked blocks cannot be dragged.
 */

export class BlockDrag {

    constructor(model, pageView, selection, indicators) {
        this.model     = model;
        this.pageView  = pageView;
        this.selection = selection;
        this.indicators = indicators;

        this._drag = null;

        this._bind();
    }

    _bind() {
        const $container = this.pageView.getContainer();

        // Start drag on mousedown on a block
        $container.on('mousedown', '.block', (e) => {
            if ($(e.target).hasClass('resize-handle')) return;

            const id = $(e.currentTarget).data('block-id');
            const block = this.model.getBlock(id);
            if (!block) return;
            if (block.editable === false) return; // locked
            if (this.pageView.isEditing(id)) return;

            // Table cells are for editing: select the table, but do not start a drag.
            // Tables are moved by dragging their border strips.
            if ($(e.target).closest('.block-table-cell').length) {
                if (this.model.selectedId !== id) this.selection.select(id);
                return;
            }

            this.selection.select(id);

            this.model.beginTransaction();

            this._drag = {
                id,
                startX:      e.clientX,
                startY:      e.clientY,
                origX:        block.x,
                origY:        block.y,
                origPageId:   block.pageId
            };

            e.preventDefault();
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

            // Check if block moved to a different page (cross-page drag)
            const $currentPage = this.pageView.getPageElement(block.pageId);
            if ($currentPage && $currentPage.length) {
                const pageRect = $currentPage[0].getBoundingClientRect();

                // If the block's top-left corner is outside the current page
                if (newX < 0 || newY < 0 || newX > pageRect.width || newY > pageRect.height) {
                    // Find which page the cursor is over
                    this.pageView.pageElements.forEach(($page, pageId) => {
                        const rect = $page[0].getBoundingClientRect();
                        if (e.clientX >= rect.left && e.clientX <= rect.right &&
                            e.clientY >= rect.top  && e.clientY <= rect.bottom) {
                            if (pageId !== block.pageId) {
                                // Switch to new page
                                const oldRect = $currentPage[0].getBoundingClientRect();
                                newX = this._drag.origX + dx; // keep absolute
                                newY = this._drag.origY + dy;
                                // Recalculate relative to new page
                                newX = e.clientX - rect.left;
                                newY = e.clientY - rect.top;
                                this.model.updateBlock(this._drag.id, { pageId });
                                this.pageView.renderAll();
                            }
                        }
                    });
                }
            }

            // Get current page dimensions for clamping
            const page = this.model.getPage(block.pageId);
            const pageW = page ? page.width  : 794;
            const pageH = page ? page.height : 1123;

            // Clamp to page bounds
            newX = Math.max(0, Math.min(newX, pageW - block.width));
            newY = Math.max(0, Math.min(newY, pageH - block.height));

            this.model.updateBlock(this._drag.id, { x: newX, y: newY });
            this.pageView.renderBlock(this._drag.id);
            this.indicators.show(this.model.getBlock(this._drag.id));
        });

        $(document).on('mouseup', () => {
            if (this._drag) this.model.endTransaction();
            this._drag = null;
        });
    }
}
