/**
 * context-menu.js — Reusable context menu component with rich item model
 *
 * Base class supporting item types: normal, checkbox (left/right side),
 * slider, and submenu. Each item has an isActive flag — inactive items
 * are grayed out and do not handle click events.
 *
 * Item model:
 *   { id, label, action, isActive, type, checked, checkboxSide,
 *     submenu, min, max, value, onChange }
 *
 * Child classes (context-menu-builders.js) build the item arrays and
 * can set isActive = false on inapplicable items.
 */

export class ContextMenu {

    constructor() {
        this._$menu = null;
        this._$submenu = null;
        this._create();
        this._bind();
    }

    _create() {
        this._$menu = $('<div>')
            .addClass('context-menu')
            .css('display', 'none')
            .appendTo('body');
    }

    _bind() {
        $(document).on('click.contextmenu', (e) => {
            // Don't close if clicking inside the menu or a submenu
            if ($(e.target).closest('.context-menu').length) return;
            this.hide();
        });

        $(document).on('keydown.contextmenu', (e) => {
            if (e.key === 'Escape') this.hide();
        });

        $(document).on('scroll.contextmenu', () => this.hide());
        $(window).on('resize.contextmenu', () => this.hide());

        this._$menu.on('contextmenu', (e) => e.preventDefault());
    }

    /**
     * Show the context menu at the given screen coordinates.
     * @param {number} clientX
     * @param {number} clientY
     * @param {Array} items
     */
    show(clientX, clientY, items) {
        this.hide();
        this._$menu.empty();
        this._renderItems(this._$menu, items);

        this._$menu.css({
            left: clientX + 'px',
            top:  clientY + 'px',
            display: 'block'
        });

        // Adjust position if overflowing viewport
        const menuW = this._$menu.outerWidth();
        const menuH = this._$menu.outerHeight();
        const winW  = $(window).width();
        const winH  = $(window).height();

        let left = clientX;
        let top  = clientY;

        if (left + menuW > winW) left = winW - menuW - 4;
        if (top + menuH > winH)  top  = winH - menuH - 4;
        if (left < 0) left = 4;
        if (top < 0)  top  = 4;

        this._$menu.css({ left: left + 'px', top: top + 'px' });
    }

    /**
     * Render a list of items into a container.
     * @private
     */
    _renderItems($container, items) {
        items.forEach(item => {
            const type = item.type || 'normal';
            let $item;

            switch (type) {
                case 'checkbox':
                    $item = this._createCheckboxItem(item);
                    break;
                case 'slider':
                    $item = this._createSliderItem(item);
                    break;
                case 'submenu':
                    $item = this._createSubmenuItem(item);
                    break;
                default:
                    $item = this._createNormalItem(item);
            }

            // Apply inactive state
            if (item.isActive === false) {
                $item.addClass('context-menu-item-inactive');
            }

            $container.append($item);
        });
    }

    /**
     * Create a normal menu item.
     * @private
     */
    _createNormalItem(item) {
        const $item = $('<div>')
            .addClass('context-menu-item')
            .text(item.label);

        if (item.isActive !== false) {
            $item.on('click', (e) => {
                e.stopPropagation();
                this.hide();
                if (typeof item.action === 'function') item.action();
            });
        }

        return $item;
    }

    /**
     * Create a checkbox menu item.
     * @private
     */
    _createCheckboxItem(item) {
        const $item = $('<div>').addClass('context-menu-item context-menu-checkbox-item');

        const $checkbox = $('<input>')
            .attr('type', 'checkbox')
            .prop('checked', !!item.checked);

        const $label = $('<span>').addClass('context-menu-item-label').text(item.label);

        if (item.checkboxSide === 'left') {
            $item.append($checkbox).append($label);
        } else {
            // Right side (default)
            $item.append($label).append($checkbox);
        }

        if (item.isActive !== false) {
            // Click directly on the checkbox: the browser's native toggle
            // has already flipped the checked state, so just read the new
            // value and invoke the action. stopPropagation keeps the menu open.
            $checkbox.on('click', (e) => {
                e.stopPropagation();
                if (typeof item.action === 'function') item.action($checkbox.prop('checked'));
            });

            // Click on the label (a <span>, not a <label>): no native toggle
            // occurs, so toggle manually and invoke the action.
            $label.on('click', (e) => {
                e.stopPropagation();
                e.preventDefault();
                const checked = !$checkbox.prop('checked');
                $checkbox.prop('checked', checked);
                if (typeof item.action === 'function') item.action(checked);
            });
        }

        return $item;
    }

    /**
     * Create a slider menu item.
     * @private
     */
    _createSliderItem(item) {
        const $item = $('<div>').addClass('context-menu-item context-menu-slider-item');

        const $label = $('<div>').addClass('context-menu-slider-label').text(item.label);
        const $sliderRow = $('<div>').addClass('context-menu-slider-row');

        const $slider = $('<input>')
            .attr('type', 'range')
            .attr('min', item.min ?? 0)
            .attr('max', item.max ?? 100)
            .val(item.value ?? 100);

        const $valueLabel = $('<span>')
            .addClass('context-menu-slider-value')
            .text(item.value ?? 100);

        $sliderRow.append($slider).append($valueLabel);
        $item.append($label).append($sliderRow);

        if (item.isActive !== false) {
            $slider.on('input', (e) => {
                e.stopPropagation();
                const val = parseInt(e.target.value, 10);
                $valueLabel.text(val);
                if (typeof item.onChange === 'function') item.onChange(val);
            });
            // Prevent click on slider from closing the menu
            $item.on('click', (e) => e.stopPropagation());
            $item.on('mousedown', (e) => e.stopPropagation());
        }

        return $item;
    }

    /**
     * Create a submenu item.
     * @private
     */
    _createSubmenuItem(item) {
        const $item = $('<div>').addClass('context-menu-item context-menu-submenu-item');
        const $label = $('<span>').text(item.label);
        const $arrow = $('<span>').addClass('context-menu-submenu-arrow').text('▶');
        $item.append($label).append($arrow);

        if (item.isActive !== false && item.submenu && item.submenu.length) {
            let $submenu = null;

            const showSubmenu = (e) => {
                e.stopPropagation();
                if ($submenu) {
                    $submenu.remove();
                    $submenu = null;
                    return;
                }

                $submenu = $('<div>').addClass('context-menu context-submenu');
                this._renderItems($submenu, item.submenu);
                $item.append($submenu);

                // Position submenu to the right
                const itemOffset = $item.offset();
                const subW = $submenu.outerWidth();
                const subH = $submenu.outerHeight();
                const winW = $(window).width();
                const winH = $(window).height();

                let left = $item.outerWidth();
                let top = 0;

                // If not enough space to the right, show to the left
                if (itemOffset.left + $item.outerWidth() + subW > winW) {
                    left = -subW;
                }
                if (itemOffset.top + subH > winH) {
                    top = -(subH - $item.outerHeight());
                }

                $submenu.css({
                    left: left + 'px',
                    top: top + 'px',
                    display: 'block'
                });
            };

            $item.on('click', showSubmenu);
            $item.on('mouseenter', (e) => {
                // Auto-show on hover for better UX
                if ($submenu) return;
                showSubmenu(e);
            });
        }

        return $item;
    }

    hide() {
        this._$menu.css('display', 'none');
        this._$menu.empty();
        $('.context-submenu').remove();
    }
}
