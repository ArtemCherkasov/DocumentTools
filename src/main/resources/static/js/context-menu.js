/**
 * context-menu.js — Reusable context menu component
 *
 * A generic floating menu that can be shown at any screen position with
 * configurable menu items.  Not coupled to any specific object type —
 * callers provide the items and their actions.
 *
 * Usage:
 *   const menu = new ContextMenu();
 *   menu.show(e.clientX, e.clientY, [
 *       { label: 'Удалить', action: () => doSomething() }
 *   ]);
 */

export class ContextMenu {

    constructor() {
        /** @type {jQuery} menu DOM element */
        this._$menu = null;

        this._create();
        this._bind();
    }

    /**
     * Create the menu DOM element (hidden by default).
     * @private
     */
    _create() {
        this._$menu = $('<div>')
            .addClass('context-menu')
            .css('display', 'none')
            .appendTo('body');
    }

    /**
     * Wire global events to close the menu.
     * @private
     */
    _bind() {
        // Close on click anywhere (including menu items — action runs first)
        $(document).on('click', () => {
            this.hide();
        });

        // Close on Escape
        $(document).on('keydown', (e) => {
            if (e.key === 'Escape') {
                this.hide();
            }
        });

        // Close on scroll or window resize
        $(document).on('scroll', () => this.hide());
        $(window).on('resize', () => this.hide());

        // Prevent the browser's native context menu inside our custom menu
        this._$menu.on('contextmenu', (e) => e.preventDefault());
    }

    /**
     * Show the context menu at the given screen coordinates.
     * @param {number} clientX — mouse client X
     * @param {number} clientY — mouse client Y
     * @param {Array<{label: string, action: Function}>} items
     */
    show(clientX, clientY, items) {
        this._$menu.empty();

        items.forEach(item => {
            const $item = $('<div>')
                .addClass('context-menu-item')
                .text(item.label)
                .on('click', (e) => {
                    e.stopPropagation();
                    this.hide();
                    if (typeof item.action === 'function') {
                        item.action();
                    }
                });

            this._$menu.append($item);
        });

        // Position and show, then adjust if overflowing viewport
        this._$menu.css({
            left: clientX + 'px',
            top:  clientY + 'px',
            display: 'block'
        });

        // Adjust position if menu would overflow the right/bottom edge
        const menuW = this._$menu.outerWidth();
        const menuH = this._$menu.outerHeight();
        const winW  = $(window).width();
        const winH  = $(window).height();

        let left = clientX;
        let top  = clientY;

        if (left + menuW > winW) left = winW - menuW - 4;
        if (top + menuH > winH)  top  = winH - menuH - 4;

        this._$menu.css({ left: left + 'px', top: top + 'px' });
    }

    /**
     * Hide the context menu.
     */
    hide() {
        this._$menu.css('display', 'none');
    }
}
