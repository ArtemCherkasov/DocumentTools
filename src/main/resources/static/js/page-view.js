/**
 * page-view.js — Manages multiple page elements in #pages-container
 *
 * Responsibilities:
 *   - Create/remove page DOM elements based on model state
 *   - Re-render all blocks across all pages
 *   - Track the active page
 *   - Handle clicks on empty page area (deselect + set active)
 */

import { BlockRenderer } from './block-renderer.js';

export class PageView {

    /**
     * @param {jQuery}        $container  — jQuery-wrapped #pages-container element
     * @param {DocumentModel} model
     */
    constructor($container, model) {
        this.$container = $container;
        this.model      = model;
        /** @type {Map<number, jQuery>} pageId → page element */
        this.pageElements = new Map();
        /** @type {Map<number, BlockRenderer>} pageId → renderer */
        this.renderers    = new Map();
        /** @type {Set<number>} blocks currently in editing mode */
        this._editingIds  = new Set();
    }

    /**
     * Get the BlockRenderer for a specific page (creating if needed).
     * @param   {number} pageId
     * @returns {BlockRenderer}
     */
    getRenderer(pageId) {
        return this.renderers.get(pageId);
    }

    /**
     * Get the default renderer (active page).
     * @returns {BlockRenderer}
     */
    getActiveRenderer() {
        return this.renderers.get(this.model.activePageId);
    }

    /**
     * Get the pages-container jQuery element.
     * @returns {jQuery}
     */
    getContainer() {
        return this.$container;
    }

    /**
     * Get a specific page element.
     * @param   {number} pageId
     * @returns {jQuery}
     */
    getPageElement(pageId) {
        return this.pageElements.get(pageId);
    }

    /**
     * Get the active page element.
     * @returns {jQuery}
     */
    getActivePageElement() {
        return this.pageElements.get(this.model.activePageId);
    }

    /**
     * Mark a block as editing (or not).
     */
    setEditing(id, isEditing) {
        if (isEditing) this._editingIds.add(id);
        else           this._editingIds.delete(id);
    }

    isEditing(id) {
        return this._editingIds.has(id);
    }

    /**
     * Rebuild all page elements from the model and render all blocks.
     */
    renderPages() {
        this.$container.empty();
        this.pageElements.clear();
        this.renderers.clear();

        this.model.pages.forEach(page => {
            const $page = $('<div>')
                .addClass('page')
                .attr('data-page-id', page.id)
                .css({
                    width:  page.width + 'px',
                    height: page.height + 'px'
                });

            if (page.id === this.model.activePageId) {
                $page.addClass('active-page');
            }

            this.$container.append($page);
            this.pageElements.set(page.id, $page);
            this.renderers.set(page.id, new BlockRenderer($page));
        });

        this.renderAll();
    }

    /**
     * Update a single page's geometry (used on orientation change).
     */
    updatePageGeometry(pageId) {
        const page = this.model.getPage(pageId);
        if (!page) return;
        const $page = this.pageElements.get(pageId);
        if (!$page) return;
        $page.css({
            width:  page.width + 'px',
            height: page.height + 'px'
        });
    }

    /**
     * Re-render every block across all pages.
     */
    renderAll() {
        const selId = this.model.selectedId;

        // Clear all pages and re-render
        this.model.pages.forEach(page => {
            const $page = this.pageElements.get(page.id);
            const renderer = this.renderers.get(page.id);
            if (!$page || !renderer) return;

            // Toggle active page class
            $page.toggleClass('active-page', page.id === this.model.activePageId);

            // Get blocks for this page (including repeated images)
            const blocks = this.model.getBlocksForPage(page.id);

            // Remove DOM elements for blocks no longer on this page
            const currentIds = new Set(blocks.map(b => b.id));
            $page.find('.block').each((_, el) => {
                const id = $(el).data('block-id');
                if (!currentIds.has(id)) {
                    $(el).remove();
                }
            });

            blocks.forEach(block => {
                renderer.renderBlock(
                    block,
                    block.id === selId,
                    this.isEditing(block.id)
                );
            });
        });
    }

    /**
     * Render a single block (used for incremental updates).
     */
    renderBlock(id) {
        const block = this.model.getBlock(id);
        if (!block) return;

        // For repeated images, re-render all pages
        if (block.type === 'image' && block.repeatInDocument) {
            this.renderAll();
            return;
        }

        const renderer = this.renderers.get(block.pageId);
        if (!renderer) return;
        renderer.renderBlock(
            block,
            block.id === this.model.selectedId,
            this.isEditing(block.id)
        );
    }

    /**
     * Remove a block's DOM and clean up editing state.
     */
    removeBlock(id) {
        this._editingIds.delete(id);
        // Remove from all pages (it might be a repeated image)
        this.pageElements.forEach($page => {
            $page.find(`.block[data-block-id="${id}"]`).remove();
        });
    }

    /**
     * Find a block element across all pages.
     */
    getBlockEl(id) {
        return this.$container.find(`.block[data-block-id="${id}"]`);
    }

    /**
     * Wire empty-page-click to deselect + set active page.
     */
    bindEmptyClick(onEmptyClick) {
        this.$container.on('mousedown', '.page', (e) => {
            if (e.target === e.currentTarget) {
                const pageId = $(e.currentTarget).data('page-id');
                this.model.setActivePage(pageId);
                onEmptyClick();
            }
        });
    }
}
