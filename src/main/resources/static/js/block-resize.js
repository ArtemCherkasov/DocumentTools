/**
 * block-resize.js — Block resize handler (8 handles)
 *
 * Uses jQuery event delegation on #page.  When the user mousedowns on a
 * .resize-handle, the parent block becomes resizable in that direction.
 * Geometry is updated live and clamped to minimum sizes and page bounds.
 */

import { PAGE_WIDTH, PAGE_HEIGHT, MIN_BLOCK_WIDTH, MIN_BLOCK_HEIGHT } from './constants.js';

/**
 * Resize logic per direction.
 * Each function receives (orig, dx, dy) where orig = {x, y, w, h}
 * and returns {x, y, w, h}.
 */
const RESIZERS = {
    nw: (o, dx, dy) => ({ x: o.x + dx, y: o.y + dy, w: o.w - dx, h: o.h - dy }),
    n:  (o, dx, dy) => ({ x: o.x,      y: o.y + dy, w: o.w,      h: o.h - dy }),
    ne: (o, dx, dy) => ({ x: o.x,      y: o.y + dy, w: o.w + dx, h: o.h - dy }),
    e:  (o, dx, dy) => ({ x: o.x,      y: o.y,      w: o.w + dx, h: o.h }),
    se: (o, dx, dy) => ({ x: o.x,      y: o.y,      w: o.w + dx, h: o.h + dy }),
    s:  (o, dx, dy) => ({ x: o.x,      y: o.y,      w: o.w,      h: o.h + dy }),
    sw: (o, dx, dy) => ({ x: o.x + dx, y: o.y,      w: o.w - dx, h: o.h + dy }),
    w:  (o, dx, dy) => ({ x: o.x + dx, y: o.y,      w: o.w - dx, h: o.h })
};

export class BlockResize {

    /**
     * @param {DocumentModel}      model
     * @param {PageView}           pageView
     * @param {DistanceIndicators} indicators
     */
    constructor(model, pageView, indicators) {
        this.model     = model;
        this.pageView  = pageView;
        this.indicators = indicators;

        /** @type {Object|null} resize state */
        this._resize = null;

        this._bind();
    }

    /**
     * Wire jQuery event handlers.
     * @private
     */
    _bind() {
        const $page = this.pageView.getPage();

        // Start resize on mousedown on a handle
        $page.on('mousedown', '.resize-handle', (e) => {
            e.stopPropagation(); // don't trigger drag
            e.preventDefault();

            const $handle = $(e.target);
            const dir     = $handle.data('handle');
            const $block  = $handle.closest('.block');
            const id      = $block.data('block-id');
            const block   = this.model.getBlock(id);
            if (!block) return;

            this._resize = {
                id,
                dir,
                startX: e.clientX,
                startY: e.clientY,
                orig:   { x: block.x, y: block.y, w: block.width, h: block.height }
            };
        });

        // Mousemove — update geometry
        $(document).on('mousemove', (e) => {
            if (!this._resize) return;

            const { id, dir, startX, startY, orig } = this._resize;
            const dx = e.clientX - startX;
            const dy = e.clientY - startY;

            const resizer = RESIZERS[dir];
            if (!resizer) return;

            let { x, y, w, h } = resizer(orig, dx, dy);

            // Clamp to minimum size; if clamped, keep original edge
            if (w < MIN_BLOCK_WIDTH) {
                if (dir.includes('w')) x = orig.x + orig.w - MIN_BLOCK_WIDTH;
                w = MIN_BLOCK_WIDTH;
            }
            if (h < MIN_BLOCK_HEIGHT) {
                if (dir.includes('n')) y = orig.y + orig.h - MIN_BLOCK_HEIGHT;
                h = MIN_BLOCK_HEIGHT;
            }

            // Clamp to page bounds
            x = Math.max(0, x);
            y = Math.max(0, y);
            w = Math.min(w, PAGE_WIDTH - x);
            h = Math.min(h, PAGE_HEIGHT - y);

            this.model.updateBlock(id, { x, y, width: w, height: h });
            this.pageView.renderBlock(id);
            this.indicators.show(this.model.getBlock(id));
        });

        // Mouseup — end resize
        $(document).on('mouseup', () => {
            this._resize = null;
        });
    }
}
