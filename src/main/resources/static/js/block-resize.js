/**
 * block-resize.js — Block resize handler (8 handles)
 *
 * Uses jQuery event delegation on #pages-container. Respects the editable
 * flag — locked blocks cannot be resized. Uses dynamic page dimensions
 * for clamping instead of static constants.
 */

import { MIN_BLOCK_WIDTH, MIN_BLOCK_HEIGHT } from './constants.js';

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

    constructor(model, pageView, indicators) {
        this.model      = model;
        this.pageView   = pageView;
        this.indicators = indicators;

        this._resize = null;

        this._bind();
    }

    _bind() {
        const $container = this.pageView.getContainer();

        $container.on('mousedown', '.resize-handle', (e) => {
            e.stopPropagation();
            e.preventDefault();

            const $handle = $(e.target);
            const dir     = $handle.data('handle');
            const $block  = $handle.closest('.block');
            const id      = $block.data('block-id');
            const block   = this.model.getBlock(id);
            if (!block) return;
            if (block.editable === false) return; // locked

            this.model.beginTransaction();

            this._resize = {
                id,
                dir,
                startX: e.clientX,
                startY: e.clientY,
                orig:   { x: block.x, y: block.y, w: block.width, h: block.height }
            };
        });

        $(document).on('mousemove', (e) => {
            if (!this._resize) return;

            const { id, dir, startX, startY, orig } = this._resize;
            const dx = e.clientX - startX;
            const dy = e.clientY - startY;

            const resizer = RESIZERS[dir];
            if (!resizer) return;

            let { x, y, w, h } = resizer(orig, dx, dy);

            if (w < MIN_BLOCK_WIDTH) {
                if (dir.includes('w')) x = orig.x + orig.w - MIN_BLOCK_WIDTH;
                w = MIN_BLOCK_WIDTH;
            }
            if (h < MIN_BLOCK_HEIGHT) {
                if (dir.includes('n')) y = orig.y + orig.h - MIN_BLOCK_HEIGHT;
                h = MIN_BLOCK_HEIGHT;
            }

            // Get dynamic page dimensions
            const block = this.model.getBlock(id);
            const page = block ? this.model.getPage(block.pageId) : null;
            const pageW = page ? page.width  : 794;
            const pageH = page ? page.height : 1123;

            x = Math.max(0, x);
            y = Math.max(0, y);
            w = Math.min(w, pageW - x);
            h = Math.min(h, pageH - y);

            this.model.updateBlock(id, { x, y, width: w, height: h });
            this.pageView.renderBlock(id);
            this.indicators.show(this.model.getBlock(id));
        });

        $(document).on('mouseup', () => {
            if (this._resize) this.model.endTransaction();
            this._resize = null;
        });
    }
}
