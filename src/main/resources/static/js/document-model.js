/**
 * document-model.js — DocumentModel class
 *
 * Single source of truth for the editor state.  Holds the list of pages,
 * blocks (each referencing a page via pageId), the currently-selected block,
 * and a tiny event emitter so views can react to changes.
 *
 * Block shape (v2.0):
 *   { id, type, pageId, x, y, width, height, text, src, zIndex,
 *     editable, opacity, repeatInDocument, style: {...} }
 *
 * Table blocks additionally have:
 *   { rows, cols, borderWidth, columnRatios, rowRatios, cells }
 */

import {
    DEFAULT_STYLE, DEFAULT_BLOCK_WIDTH, DEFAULT_BLOCK_HEIGHT,
    DEFAULT_BLOCK_X, DEFAULT_BLOCK_Y,
    PAGE_WIDTH, PAGE_HEIGHT, UNIT,
    DEFAULT_EDITABLE, DEFAULT_OPACITY, DEFAULT_REPEAT_IN_DOCUMENT,
    DEFAULT_ORIENTATION, DEFAULT_BORDER_WIDTH,
    DEFAULT_TABLE_ROWS, DEFAULT_TABLE_COLS, SCHEMA_VERSION
} from './constants.js';

export class DocumentModel {

    constructor() {
        /** @type {Array<Object>} */
        this.blocks = [];

        /** @type {Array<Object>} pages */
        this.pages = [{
            id:          1,
            width:       PAGE_WIDTH,
            height:      PAGE_HEIGHT,
            unit:        UNIT,
            orientation: DEFAULT_ORIENTATION
        }];

        /** @type {number} */
        this.activePageId = 1;

        /** @type {number} */
        this.nextPageId = 2;

        /** @type {number} */
        this.nextId = 1;

        /** @type {number|null} */
        this.selectedId = null;

        /** @type {string} — schema version */
        this.version = SCHEMA_VERSION;

        /** @type {string} — document name (for standard documents) */
        this.name = '';

        /** @type {number} — next z-index for layering */
        this._nextZIndex = 1;

        // --- undo/redo ---
        this._undoStack   = [];
        this._redoStack   = [];
        this._batchActive = false;
        this._maxHistory  = 50;

        // --- minimal event emitter ---
        this._listeners = {};
    }

    /* ----------------------------------------------------------------------
       Event emitter
       ---------------------------------------------------------------------- */

    on(event, cb) {
        (this._listeners[event] ||= []).push(cb);
    }

    _emit(event, data) {
        (this._listeners[event] || []).forEach(cb => cb(data));
    }

    /* ----------------------------------------------------------------------
       Undo / Redo
       ---------------------------------------------------------------------- */

    _checkpoint() {
        if (this._batchActive) return;
        this._undoStack.push(JSON.parse(JSON.stringify(this.toJSON())));
        this._redoStack = [];
        if (this._undoStack.length > this._maxHistory) this._undoStack.shift();
    }

    beginTransaction() {
        if (this._batchActive) return;
        this._undoStack.push(JSON.parse(JSON.stringify(this.toJSON())));
        this._redoStack = [];
        if (this._undoStack.length > this._maxHistory) this._undoStack.shift();
        this._batchActive = true;
    }

    endTransaction() {
        this._batchActive = false;
    }

    undo() {
        if (this._undoStack.length === 0) return false;
        this._redoStack.push(JSON.parse(JSON.stringify(this.toJSON())));
        const snapshot = this._undoStack.pop();
        this.fromJSON(snapshot, false);
        return true;
    }

    redo() {
        if (this._redoStack.length === 0) return false;
        this._undoStack.push(JSON.parse(JSON.stringify(this.toJSON())));
        const snapshot = this._redoStack.pop();
        this.fromJSON(snapshot, false);
        return true;
    }

    clearHistory() {
        this._undoStack = [];
        this._redoStack = [];
    }

    /* ----------------------------------------------------------------------
       Block CRUD
       ---------------------------------------------------------------------- */

    addBlock(partial = {}) {
        this._checkpoint();
        const block = {
            id:                this.nextId++,
            type:              partial.type    || 'text',
            pageId:            partial.pageId  ?? this.activePageId,
            x:                 partial.x       ?? DEFAULT_BLOCK_X,
            y:                 partial.y       ?? DEFAULT_BLOCK_Y,
            width:             partial.width   ?? DEFAULT_BLOCK_WIDTH,
            height:            partial.height  ?? DEFAULT_BLOCK_HEIGHT,
            text:              partial.text    || '',
            src:               partial.src     || null,
            zIndex:            this._nextZIndex++,
            editable:          partial.editable          ?? DEFAULT_EDITABLE,
            opacity:           partial.opacity           ?? DEFAULT_OPACITY,
            repeatInDocument:  partial.repeatInDocument  ?? DEFAULT_REPEAT_IN_DOCUMENT,
            style:             { ...DEFAULT_STYLE, ...(partial.style || {}) }
        };

        // Table-specific fields
        if (block.type === 'table') {
            block.rows         = partial.rows         ?? DEFAULT_TABLE_ROWS;
            block.cols         = partial.cols         ?? DEFAULT_TABLE_COLS;
            block.borderWidth  = partial.borderWidth  ?? DEFAULT_BORDER_WIDTH;
            block.columnRatios = partial.columnRatios ?? this._evenRatios(block.cols);
            block.rowRatios    = partial.rowRatios    ?? this._evenRatios(block.rows);
            block.cells        = partial.cells        ?? this._initCells(block.rows, block.cols);
        }

        this.blocks.push(block);
        this.selectedId = block.id;
        this._emit('change', { type: 'add', block });
        this._emit('select', block.id);
        return block;
    }

    removeBlock(id) {
        this._checkpoint();
        const idx = this.blocks.findIndex(b => b.id === id);
        if (idx === -1) return;
        this.blocks.splice(idx, 1);
        if (this.selectedId === id) this.selectedId = null;
        this._emit('change', { type: 'remove', id });
        this._emit('select', this.selectedId);
    }

    getBlock(id) {
        return this.blocks.find(b => b.id === id);
    }

    getSelected() {
        return this.selectedId !== null ? this.getBlock(this.selectedId) : null;
    }

    updateBlock(id, patch) {
        this._checkpoint();
        const block = this.getBlock(id);
        if (!block) return;

        // Merge top-level fields
        for (const key of ['x', 'y', 'width', 'height', 'text', 'src',
                           'editable', 'opacity', 'repeatInDocument', 'pageId',
                           'rows', 'cols', 'borderWidth', 'columnRatios', 'rowRatios', 'cells']) {
            if (patch[key] !== undefined) block[key] = patch[key];
        }

        // Deep-merge style sub-object
        if (patch.style) {
            block.style = { ...block.style, ...patch.style };
        }

        this._emit('change', { type: 'update', block });
    }

    /* ----------------------------------------------------------------------
       Page CRUD
       ---------------------------------------------------------------------- */

    addPage(partial = {}) {
        this._checkpoint();
        const lastPage = this.pages[this.pages.length - 1];
        const page = {
            id:          this.nextPageId++,
            width:       partial.width       ?? PAGE_WIDTH,
            height:      partial.height      ?? PAGE_HEIGHT,
            unit:        partial.unit        ?? UNIT,
            orientation: partial.orientation ?? (lastPage ? lastPage.orientation : DEFAULT_ORIENTATION)
        };

        // Swap dimensions if landscape
        if (page.orientation === 'landscape') {
            page.width  = PAGE_HEIGHT;
            page.height = PAGE_WIDTH;
        }

        this.pages.push(page);
        this.activePageId = page.id;
        this._emit('change', { type: 'page-add', page });
        this._emit('select-page', page.id);
        return page;
    }

    removePage(id) {
        this._checkpoint();
        if (this.pages.length <= 1) return; // keep at least one page
        const idx = this.pages.findIndex(p => p.id === id);
        if (idx === -1) return;
        this.pages.splice(idx, 1);
        this.blocks = this.blocks.filter(b => b.pageId !== id);
        if (this.activePageId === id) {
            this.activePageId = this.pages[0].id;
        }
        this._emit('change', { type: 'page-remove', id });
        this._emit('select-page', this.activePageId);
    }

    getPage(id) {
        return this.pages.find(p => p.id === id);
    }

    getActivePage() {
        return this.getPage(this.activePageId);
    }

    setActivePage(id) {
        this.activePageId = id;
        this._emit('select-page', id);
    }

    updatePage(id, patch) {
        const page = this.getPage(id);
        if (!page) return;
        Object.assign(page, patch);
        this._emit('change', { type: 'page-update', page });
    }

    setOrientation(pageId, orientation) {
        this._checkpoint();
        const page = this.getPage(pageId);
        if (!page) return;
        page.orientation = orientation;
        if (orientation === 'landscape') {
            page.width  = PAGE_HEIGHT;
            page.height = PAGE_WIDTH;
        } else {
            page.width  = PAGE_WIDTH;
            page.height = PAGE_HEIGHT;
        }
        this._emit('change', { type: 'page-update', page });
    }

    /* ----------------------------------------------------------------------
       Table helpers
       ---------------------------------------------------------------------- */

    addTableRow(blockId) {
        this._checkpoint();
        const block = this.getBlock(blockId);
        if (!block || block.type !== 'table') return;
        block.rows++;
        block.rowRatios = this._evenRatios(block.rows);
        block.cells = this._initCells(block.rows, block.cols, block.cells);
        this._emit('change', { type: 'update', block });
    }

    removeTableRow(blockId) {
        this._checkpoint();
        const block = this.getBlock(blockId);
        if (!block || block.type !== 'table' || block.rows <= 1) return;
        block.rows--;
        block.rowRatios = this._evenRatios(block.rows);
        // Keep the first `rows` rows, dropping the last one
        block.cells = this._initCells(block.rows, block.cols, block.cells);
        this._emit('change', { type: 'update', block });
    }

    addTableColumn(blockId) {
        this._checkpoint();
        const block = this.getBlock(blockId);
        if (!block || block.type !== 'table') return;
        const oldCols = block.cols;
        block.cols = oldCols + 1;
        block.columnRatios = this._evenRatios(block.cols);
        // Remap cells because the row stride changed
        const newCells = [];
        for (let r = 0; r < block.rows; r++) {
            for (let c = 0; c < block.cols; c++) {
                if (c < oldCols && block.cells[r * oldCols + c]) {
                    newCells.push(block.cells[r * oldCols + c]);
                } else {
                    newCells.push({ text: '', style: { ...DEFAULT_STYLE } });
                }
            }
        }
        block.cells = newCells;
        this._emit('change', { type: 'update', block });
    }

    removeTableColumn(blockId) {
        this._checkpoint();
        const block = this.getBlock(blockId);
        if (!block || block.type !== 'table' || block.cols <= 1) return;
        const oldCols = block.cols;
        block.cols = oldCols - 1;
        block.columnRatios = this._evenRatios(block.cols);
        const newCells = [];
        for (let r = 0; r < block.rows; r++) {
            for (let c = 0; c < block.cols; c++) {
                newCells.push(block.cells[r * oldCols + c] || { text: '', style: { ...DEFAULT_STYLE } });
            }
        }
        block.cells = newCells;
        this._emit('change', { type: 'update', block });
    }

    updateCell(blockId, row, col, patch) {
        this._checkpoint();
        const block = this.getBlock(blockId);
        if (!block || block.type !== 'table') return;
        const idx = row * block.cols + col;
        if (!block.cells[idx]) block.cells[idx] = { text: '', style: { ...DEFAULT_STYLE } };
        if (patch.text !== undefined) block.cells[idx].text = patch.text;
        if (patch.style) block.cells[idx].style = { ...block.cells[idx].style, ...patch.style };
        this._emit('change', { type: 'update', block });
    }

    /* ----------------------------------------------------------------------
       Block query for rendering (includes repeated images)
       ---------------------------------------------------------------------- */

    getBlocksForPage(pageId) {
        const result = [];
        const pageIndex = this.pages.findIndex(p => p.id === pageId);
        for (const block of this.blocks) {
            if (block.pageId === pageId) {
                result.push(block);
            } else if (block.type === 'image' && block.repeatInDocument) {
                const blockPageIndex = this.pages.findIndex(p => p.id === block.pageId);
                if (blockPageIndex !== -1 && blockPageIndex <= pageIndex) {
                    result.push(block);
                }
            }
        }
        return result;
    }

    /* ----------------------------------------------------------------------
       Selection
       ---------------------------------------------------------------------- */

    setSelected(id) {
        this.selectedId = id;
        // Also set the block's page as active
        const block = this.getBlock(id);
        if (block) this.activePageId = block.pageId;
        this._emit('select', id);
    }

    clearSelection() {
        this.setSelected(null);
    }

    /* ----------------------------------------------------------------------
       Serialisation
       ---------------------------------------------------------------------- */

    toJSON() {
        return {
            version: this.version,
            name:    this.name,
            pages:   this.pages.map(p => ({ ...p })),
            blocks:  this.blocks.map(b => {
                const out = {
                    id:                b.id,
                    type:              b.type,
                    pageId:            b.pageId,
                    x:                 Math.round(b.x),
                    y:                 Math.round(b.y),
                    width:             Math.round(b.width),
                    height:            Math.round(b.height),
                    text:              b.text,
                    src:               b.src || null,
                    zIndex:            b.zIndex,
                    editable:          b.editable,
                    opacity:           b.opacity,
                    repeatInDocument:  b.repeatInDocument,
                    style:             { ...b.style }
                };
                if (b.type === 'table') {
                    out.rows         = b.rows;
                    out.cols         = b.cols;
                    out.borderWidth  = b.borderWidth;
                    out.columnRatios = b.columnRatios;
                    out.rowRatios    = b.rowRatios;
                    out.cells        = b.cells;
                }
                return out;
            })
        };
    }

    fromJSON(json, resetHistory = true) {
        this.version = json.version || SCHEMA_VERSION;
        this.name    = json.name || '';

        // Backward compat: if 'pages' missing but 'page' exists, create single page
        if (json.pages && json.pages.length > 0) {
            this.pages = json.pages.map((p, i) => ({
                id:          p.id || (i + 1),
                width:       p.width  || PAGE_WIDTH,
                height:      p.height || PAGE_HEIGHT,
                unit:        p.unit   || UNIT,
                orientation: p.orientation || DEFAULT_ORIENTATION
            }));
        } else if (json.page) {
            this.pages = [{
                id:          1,
                width:       json.page.width  || PAGE_WIDTH,
                height:      json.page.height || PAGE_HEIGHT,
                unit:        json.page.unit   || UNIT,
                orientation: json.page.orientation || DEFAULT_ORIENTATION
            }];
        } else {
            this.pages = [{ id: 1, width: PAGE_WIDTH, height: PAGE_HEIGHT, unit: UNIT, orientation: DEFAULT_ORIENTATION }];
        }

        this.blocks = (json.blocks || []).map(b => ({
            ...b,
            pageId:           b.pageId ?? this.pages[0].id,
            src:              b.src || null,
            editable:         b.editable         ?? DEFAULT_EDITABLE,
            opacity:          b.opacity          ?? DEFAULT_OPACITY,
            repeatInDocument: b.repeatInDocument ?? DEFAULT_REPEAT_IN_DOCUMENT,
            style:            { ...DEFAULT_STYLE, ...(b.style || {}) }
        }));

        // Ensure table blocks have all table fields
        this.blocks.forEach(b => {
            if (b.type === 'table') {
                b.rows         = b.rows         ?? DEFAULT_TABLE_ROWS;
                b.cols         = b.cols         ?? DEFAULT_TABLE_COLS;
                b.borderWidth  = b.borderWidth  ?? DEFAULT_BORDER_WIDTH;
                b.columnRatios = b.columnRatios ?? this._evenRatios(b.cols);
                b.rowRatios    = b.rowRatios    ?? this._evenRatios(b.rows);
                b.cells        = b.cells        ?? this._initCells(b.rows, b.cols);
            }
        });

        this.nextId       = this.blocks.length ? Math.max(...this.blocks.map(b => b.id)) + 1 : 1;
        this.nextPageId   = this.pages.length  ? Math.max(...this.pages.map(p => p.id)) + 1 : 1;
        this._nextZIndex  = this.blocks.length ? Math.max(...this.blocks.map(b => b.zIndex || 0)) + 1 : 1;
        this.activePageId = this.pages[0].id;
        this.selectedId   = null;
        if (resetHistory) this.clearHistory();
        this._emit('change', { type: 'load' });
    }

    /* ----------------------------------------------------------------------
       Private helpers
       ---------------------------------------------------------------------- */

    _evenRatios(n) {
        return Array.from({ length: n }, () => 1 / n);
    }

    _initCells(rows, cols, existingCells = []) {
        const cells = [];
        for (let r = 0; r < rows; r++) {
            for (let c = 0; c < cols; c++) {
                const idx = r * cols + c;
                cells.push(existingCells[idx] || { text: '', style: { ...DEFAULT_STYLE } });
            }
        }
        return cells;
    }
}
