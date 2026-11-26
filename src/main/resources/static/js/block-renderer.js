/**
 * block-renderer.js — Translates model blocks into DOM elements
 *
 * Each block is an absolutely-positioned <div> inside #page.  This module
 * handles creation, geometry updates, style application, handle rendering,
 * and text synchronisation.  It does NOT handle events (those live in
 * block-drag.js, block-resize.js, block-edit.js).
 */

/** Resize-handle directions in clockwise order starting from top-left */
const HANDLE_DIRECTIONS = ['nw', 'n', 'ne', 'e', 'se', 's', 'sw', 'w'];

/**
 * BlockRenderer
 */
export class BlockRenderer {

    /**
     * @param {jQuery} $page — jQuery-wrapped #page element
     */
    constructor($page) {
        this.$page = $page;
    }

    /**
     * Render (or update) a single block in the DOM.
     * @param {Object}  block           — model block
     * @param {boolean} isSelected      — whether the block is selected
     * @param {boolean} [isEditing]     — whether the block is being text-edited
     * @returns {jQuery} the block element
     */
    renderBlock(block, isSelected, isEditing = false) {
        let $el = this.$page.find(`.block[data-block-id="${block.id}"]`);

        if ($el.length === 0) {
            $el = this._createBlockEl(block);
            this.$page.append($el);
        }

        this.applyGeometry($el, block);
        this.applyStyle($el, block.style);
        this.syncText($el, block, isEditing);

        // Selection + handles
        $el.toggleClass('selected', isSelected);
        $el.toggleClass('editing', isEditing);

        if (isSelected && !isEditing) {
            this.renderHandles($el);
        } else {
            $el.find('.resize-handle').remove();
        }

        return $el;
    }

    /**
     * Create the base DOM element for a block.
     * @private
     */
    _createBlockEl(block) {
        const $el = $('<div>')
            .addClass('block')
            .attr('data-block-id', block.id);

        if (block.type === 'image') {
            $el.addClass('image-block');
            $el.append($('<img>'));
        }

        return $el;
    }

    /**
     * Apply position and size to the block element.
     * @param {jQuery} $el
     * @param {Object} block
     */
    applyGeometry($el, block) {
        $el.css({
            left:    block.x + 'px',
            top:     block.y + 'px',
            width:   block.width + 'px',
            height:  block.height + 'px',
            'z-index': block.zIndex || 1
        });
    }

    /**
     * Apply font / text / background styles from the style object.
     * @param {jQuery} $el
     * @param {Object} style
     */
    applyStyle($el, style) {
        // Combine text-decoration flags
        const decorations = [];
        if (style.underline)     decorations.push('underline');
        if (style.strikethrough) decorations.push('line-through');

        $el.css({
            'font-family':     style.fontFamily,
            'font-size':       style.fontSize + 'px',
            'font-weight':     style.bold ? '700' : '400',
            'font-style':      style.italic ? 'italic' : 'normal',
            'text-decoration': decorations.join(' ') || 'none',
            'text-align':      style.align,
            'line-height':     style.lineSpacing,
            'background-color': style.bgColor === 'transparent' ? 'transparent' : style.bgColor,
            'color':           style.textColor
        });
    }

    /**
     * Sync text content from model to DOM (only when not editing).
     * @param {jQuery}  $el
     * @param {Object}  block
     * @param {boolean} isEditing
     */
    syncText($el, block, isEditing = false) {
        if (block.type === 'image') {
            $el.find('img').attr('src', block.src || '');
            return;
        }
        if (isEditing) return; // don't clobber the contenteditable session
        $el.text(block.text || '');
    }

    /**
     * Append 8 resize handles to a block element (replacing any existing).
     * @param {jQuery} $el
     */
    renderHandles($el) {
        $el.find('.resize-handle').remove();

        HANDLE_DIRECTIONS.forEach(dir => {
            const $h = $('<div>')
                .addClass('resize-handle')
                .addClass('handle-' + dir)
                .attr('data-handle', dir);
            $el.append($h);
        });
    }

    /**
     * Remove a block's DOM element.
     * @param {number} id
     */
    removeBlockEl(id) {
        this.$page.find(`.block[data-block-id="${id}"]`).remove();
    }

    /**
     * Remove all block elements from the page.
     */
    clearAll() {
        this.$page.find('.block').remove();
    }

    /**
     * Find the block element by id.
     * @param   {number} id
     * @returns {jQuery}
     */
    getBlockEl(id) {
        return this.$page.find(`.block[data-block-id="${id}"]`);
    }
}

export { HANDLE_DIRECTIONS };
