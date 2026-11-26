/**
 * document-model.js — DocumentModel class
 *
 * Single source of truth for the editor state.  Holds the list of blocks,
 * the currently-selected block id, and a tiny event emitter so views can
 * react to changes without tight coupling.
 *
 * Each block has the shape:
 *   { id, type, x, y, width, height, text, style: {...} }
 *
 * The style sub-object mirrors DEFAULT_STYLE from constants.js.
 */

import {
    DEFAULT_STYLE, DEFAULT_BLOCK_WIDTH, DEFAULT_BLOCK_HEIGHT,
    DEFAULT_BLOCK_X, DEFAULT_BLOCK_Y,
    PAGE_WIDTH, PAGE_HEIGHT
} from './constants.js';

export class DocumentModel {

    constructor() {
        /** @type {Array<Object>} */
        this.blocks = [];

        /** @type {number} */
        this.nextId = 1;

        /** @type {number|null} */
        this.selectedId = null;

        /** @type {number} — schema version for JSON export */
        this.version = '1.0';

        /** @type {number} — next z-index for layering */
        this._nextZIndex = 1;

        // --- minimal event emitter ---
        this._listeners = {};
    }

    /* ----------------------------------------------------------------------
       Event emitter
       ---------------------------------------------------------------------- */

    /**
     * Subscribe to a named event ('change' | 'select').
     * @param {string}   event
     * @param {Function} cb
     */
    on(event, cb) {
        (this._listeners[event] ||= []).push(cb);
    }

    /**
     * Emit an event to all subscribers.
     * @param {string} event
     * @param {*}      [data]
     */
    _emit(event, data) {
        (this._listeners[event] || []).forEach(cb => cb(data));
    }

    /* ----------------------------------------------------------------------
       Block CRUD
       ---------------------------------------------------------------------- */

    /**
     * Create a new block and add it to the document.
     * @param {Object} [partial] — overrides for position, size, text, style
     * @returns {Object} the created block
     */
    addBlock(partial = {}) {
        const block = {
            id:      this.nextId++,
            type:    partial.type    || 'text',
            x:       partial.x       ?? DEFAULT_BLOCK_X,
            y:       partial.y       ?? DEFAULT_BLOCK_Y,
            width:   partial.width   ?? DEFAULT_BLOCK_WIDTH,
            height:  partial.height  ?? DEFAULT_BLOCK_HEIGHT,
            text:    partial.text    || '',
            src:     partial.src     || null,
            zIndex:  this._nextZIndex++,
            style:   { ...DEFAULT_STYLE, ...(partial.style || {}) }
        };
        this.blocks.push(block);
        this.selectedId = block.id;
        this._emit('change', { type: 'add', block });
        this._emit('select', block.id);
        return block;
    }

    /**
     * Remove a block by id.  Clears selection if the removed block was selected.
     * @param {number} id
     */
    removeBlock(id) {
        const idx = this.blocks.findIndex(b => b.id === id);
        if (idx === -1) return;
        this.blocks.splice(idx, 1);
        if (this.selectedId === id) this.selectedId = null;
        this._emit('change', { type: 'remove', id });
        this._emit('select', this.selectedId);
    }

    /**
     * Get a block by id.
     * @param   {number} id
     * @returns {Object|undefined}
     */
    getBlock(id) {
        return this.blocks.find(b => b.id === id);
    }

    /**
     * Return the currently-selected block (or null).
     * @returns {Object|null}
     */
    getSelected() {
        return this.selectedId !== null ? this.getBlock(this.selectedId) : null;
    }

    /**
     * Patch a block's properties (geometry or style).
     * Style patches are merged into the existing style object.
     * @param {number} id
     * @param {Object} patch — { x?, y?, width?, height?, text?, style?: {...} }
     */
    updateBlock(id, patch) {
        const block = this.getBlock(id);
        if (!block) return;

        // Merge top-level fields
        for (const key of ['x', 'y', 'width', 'height', 'text']) {
            if (patch[key] !== undefined) block[key] = patch[key];
        }

        // Deep-merge style sub-object
        if (patch.style) {
            block.style = { ...block.style, ...patch.style };
        }

        this._emit('change', { type: 'update', block });
    }

    /* ----------------------------------------------------------------------
       Selection
       ---------------------------------------------------------------------- */

    /**
     * Set the selected block id (or null to deselect).
     * @param {number|null} id
     */
    setSelected(id) {
        this.selectedId = id;
        this._emit('select', id);
    }

    /** Clear the current selection. */
    clearSelection() {
        this.setSelected(null);
    }

    /* ----------------------------------------------------------------------
       Serialisation (prepared for future server upload)
       ---------------------------------------------------------------------- */

    /**
     * Build a plain JS object representing the full document — ready for
     * JSON.stringify and transmission to a backend endpoint.
     * @returns {Object}
     */
    toJSON() {
        return {
            version: this.version,
            page: {
                width:  PAGE_WIDTH,
                height: PAGE_HEIGHT,
                unit:   'px'
            },
            blocks: this.blocks.map(b => ({
                id:     b.id,
                type:   b.type,
                x:      Math.round(b.x),
                y:      Math.round(b.y),
                width:  Math.round(b.width),
                height: Math.round(b.height),
                text:   b.text,
                src:    b.src || null,
                zIndex: b.zIndex,
                style:  { ...b.style }
            }))
        };
    }

    /**
     * Restore model state from a JSON object (future "load document" feature).
     * @param {Object} json
     */
    fromJSON(json) {
        this.blocks  = (json.blocks || []).map(b => ({
            ...b,
            src:   b.src || null,
            style: { ...DEFAULT_STYLE, ...(b.style || {}) }
        }));
        this.nextId    = this.blocks.length ? Math.max(...this.blocks.map(b => b.id)) + 1 : 1;
        this._nextZIndex = this.blocks.length ? Math.max(...this.blocks.map(b => b.zIndex || 0)) + 1 : 1;
        this.selectedId = null;
        this.version   = json.version || '1.0';
        this._emit('change', { type: 'load' });
    }
}

