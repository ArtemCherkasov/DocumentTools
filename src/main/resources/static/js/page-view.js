/**
 * page-view.js — Manages the #page container
 *
 * Responsibilities:
 *   - Provide a reference to the page element
 *   - Re-render all blocks from the model
 *   - Handle clicks on empty page area (deselect)
 */

import { PAGE_WIDTH, PAGE_HEIGHT } from './constants.js';
import { BlockRenderer } from './block-renderer.js';

export class PageView {

    /**
     * @param {jQuery}        $page  — jQuery-wrapped #page element
     * @param {DocumentModel} model
     */
    constructor($page, model) {
        this.$page  = $page;
        this.model  = model;
        this.renderer = new BlockRenderer($page);
        /** @type {Set<number>} blocks currently in editing mode */
        this._editingIds = new Set();
    }

    /**
     * Get the BlockRenderer instance.
     * @returns {BlockRenderer}
     */
    getRenderer() {
        return this.renderer;
    }

    /**
     * Get the page jQuery element.
     * @returns {jQuery}
     */
    getPage() {
        return this.$page;
    }

    /**
     * Mark a block as editing (or not).  The next renderAll() will respect this.
     * @param {number}  id
     * @param {boolean} isEditing
     */
    setEditing(id, isEditing) {
        if (isEditing) {
            this._editingIds.add(id);
        } else {
            this._editingIds.delete(id);
        }
    }

    /**
     * Check whether a block is currently being edited.
     * @param   {number} id
     * @returns {boolean}
     */
    isEditing(id) {
        return this._editingIds.has(id);
    }

    /**
     * Re-render every block from the model.
     */
    renderAll() {
        const selId = this.model.selectedId;
        this.model.blocks.forEach(block => {
            this.renderer.renderBlock(
                block,
                block.id === selId,
                this.isEditing(block.id)
            );
        });
    }

    /**
     * Render a single block (used for incremental updates).
     * @param {number} id
     */
    renderBlock(id) {
        const block = this.model.getBlock(id);
        if (!block) return;
        this.renderer.renderBlock(
            block,
            block.id === this.model.selectedId,
            this.isEditing(block.id)
        );
    }

    /**
     * Remove a block's DOM and clean up editing state.
     * @param {number} id
     */
    removeBlock(id) {
        this._editingIds.delete(id);
        this.renderer.removeBlockEl(id);
    }

    /**
     * Wire empty-page-click to deselect.  Called once during init.
     * @param {Function} onEmptyClick — callback when page background is clicked
     */
    bindEmptyClick(onEmptyClick) {
        this.$page.on('mousedown', (e) => {
            // Only fire if the click landed directly on #page (not a block)
            if (e.target === this.$page[0]) {
                onEmptyClick();
            }
        });
    }
}
