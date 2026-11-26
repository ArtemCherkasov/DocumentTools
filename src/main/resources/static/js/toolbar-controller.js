/**
 * toolbar-controller.js — Wires top toolbar controls to model formatting
 *
 * Each control (font family, font size, bold, italic, underline, etc.)
 * reads or updates the selected block's style.  When no block is selected
 * the toolbar is disabled.  After selection changes the toolbar syncs its
 * state (active buttons, dropdown values) to reflect the selected block.
 */

import {
    FONT_FAMILIES, FONT_SIZES, LINE_SPACINGS, COLOR_PALETTE
} from './constants.js';

export class ToolbarController {

    /**
     * @param {jQuery}          $toolbar — jQuery-wrapped #toolbar element
     * @param {DocumentModel}   model
     * @param {PageView}        pageView
     */
    constructor($toolbar, model, pageView) {
        this.$toolbar = $toolbar;
        this.model    = model;
        this.pageView = pageView;

        this._initControls();
        this._bindEvents();
    }

    /* ----------------------------------------------------------------------
       Control initialisation (populate selects, build color popovers)
       ---------------------------------------------------------------------- */

    /** @private */
    _initControls() {
        // Font family dropdown
        const $fontSel = this.$toolbar.find('#fontFamilySelect');
        FONT_FAMILIES.forEach(f => $fontSel.append($('<option>').val(f).text(f)));

        // Font size dropdown
        const $sizeSel = this.$toolbar.find('#fontSizeSelect');
        FONT_SIZES.forEach(s => $sizeSel.append($('<option>').val(s).text(s)));

        // Line spacing dropdown
        const $spacingSel = this.$toolbar.find('#lineSpacingSelect');
        LINE_SPACINGS.forEach(s => $spacingSel.append($('<option>').val(s).text(s.toFixed(2))));

        // Color popovers
        this._buildColorPopover('#bgColorPopover',  'bgColor');
        this._buildColorPopover('#textColorPopover', 'textColor');
    }

    /**
     * Build a color-picker popover with swatches.
     * @param {string} popoverSelector
     * @param {string} styleKey — 'bgColor' | 'textColor'
     * @private
     */
    _buildColorPopover(popoverSelector, styleKey) {
        const $popover = this.$toolbar.find(popoverSelector);
        $popover.empty();

        COLOR_PALETTE.forEach(color => {
            const $sw = $('<div>').addClass('color-swatch');
            if (color === 'transparent') {
                $sw.addClass('transparent').attr('data-color', 'transparent');
            } else {
                $sw.css('background-color', color).attr('data-color', color);
            }
            $popover.append($sw);
        });

        // Swatch click → apply color
        $popover.on('click', '.color-swatch', (e) => {
            const color = $(e.target).data('color');
            this._applyStyle({ [styleKey]: color });
            $popover.hide();
        });
    }

    /* ----------------------------------------------------------------------
       Event binding
       ---------------------------------------------------------------------- */

    /** @private */
    _bindEvents() {
        // Font family
        this.$toolbar.find('#fontFamilySelect').on('change', (e) => {
            this._applyStyle({ fontFamily: e.target.value });
        });

        // Font size
        this.$toolbar.find('#fontSizeSelect').on('change', (e) => {
            this._applyStyle({ fontSize: parseInt(e.target.value, 10) });
        });

        // Increase / decrease font size
        this.$toolbar.find('#fontSizeIncreaseBtn').on('click', () => {
            this._adjustFontSize(+1);
        });
        this.$toolbar.find('#fontSizeDecreaseBtn').on('click', () => {
            this._adjustFontSize(-1);
        });

        // Toggle buttons: bold, italic, underline, strikethrough
        this._bindToggle('#boldBtn',         'bold');
        this._bindToggle('#italicBtn',       'italic');
        this._bindToggle('#underlineBtn',    'underline');
        this._bindToggle('#strikethroughBtn', 'strikethrough');

        // Alignment
        this.$toolbar.find('.align-btn').on('click', (e) => {
            const align = $(e.currentTarget).data('align');
            this._applyStyle({ align });
            // Update active state
            this.$toolbar.find('.align-btn').removeClass('active');
            $(e.currentTarget).addClass('active');
        });

        // Line spacing
        this.$toolbar.find('#lineSpacingSelect').on('change', (e) => {
            this._applyStyle({ lineSpacing: parseFloat(e.target.value) });
        });

        // Color popover toggles
        this._bindColorToggle('#bgColorBtn',   '#bgColorPopover');
        this._bindColorToggle('#textColorBtn', '#textColorPopover');

        // Close popovers on outside click
        $(document).on('mousedown', (e) => {
            const $target = $(e.target);
            if (!$target.closest('.color-popover').length &&
                !$target.closest('.color-btn-wrap').length) {
                this.$toolbar.find('.color-popover').hide();
            }
        });
    }

    /**
     * Bind a toggle button to a boolean style property.
     * @private
     */
    _bindToggle(selector, styleKey) {
        this.$toolbar.find(selector).on('click', (e) => {
            const block = this.model.getSelected();
            if (!block) return;
            if (block.editable === false) return; // locked block
            const newVal = !block.style[styleKey];
            this._applyStyle({ [styleKey]: newVal });
        });
    }

    /**
     * Bind a color button to toggle its popover.
     * @private
     */
    _bindColorToggle(btnSelector, popoverSelector) {
        this.$toolbar.find(btnSelector).on('click', (e) => {
            e.stopPropagation();
            const $popover = this.$toolbar.find(popoverSelector);
            const $btn     = this.$toolbar.find(btnSelector);

            // Hide other popovers
            this.$toolbar.find('.color-popover').not($popover).hide();

            // Position popover below the button
            const offset = $btn.offset();
            $popover.css({
                left: offset.left + 'px',
                top:  (offset.top + $btn.outerHeight() + 4) + 'px'
            }).toggle();
        });
    }

    /* ----------------------------------------------------------------------
       Style application
       ---------------------------------------------------------------------- */

    /**
     * Apply a style patch to the selected block.
     * @param {Object} stylePatch
     * @private
     */
    _applyStyle(stylePatch) {
        const block = this.model.getSelected();
        if (!block) return;
        if (block.editable === false) return; // locked block
        this.model.updateBlock(block.id, { style: stylePatch });
        this.pageView.renderBlock(block.id);
        this.syncToolbar();
    }

    /**
     * Adjust font size by a delta (clamped to FONT_SIZES range).
     * @param {number} delta
     * @private
     */
    _adjustFontSize(delta) {
        const block = this.model.getSelected();
        if (!block) return;
        if (block.editable === false) return; // locked block
        const newSize = Math.max(1, block.style.fontSize + delta);
        this._applyStyle({ fontSize: newSize });
    }

    /* ----------------------------------------------------------------------
       Toolbar state sync
       ---------------------------------------------------------------------- */

    /**
     * Sync toolbar controls to reflect the selected block's style.
     * Called after selection changes or style updates.
     */
    syncToolbar() {
        const block = this.model.getSelected();

        if (!block) {
            this.$toolbar.addClass('disabled');
            this._resetToolbar();
            return;
        }

        this.$toolbar.removeClass('disabled');
        const s = block.style;

        // Dropdowns
        this.$toolbar.find('#fontFamilySelect').val(s.fontFamily);
        this.$toolbar.find('#fontSizeSelect').val(s.fontSize);
        this.$toolbar.find('#lineSpacingSelect').val(s.lineSpacing);

        // Toggle buttons
        this.$toolbar.find('#boldBtn').toggleClass('active',         s.bold);
        this.$toolbar.find('#italicBtn').toggleClass('active',       s.italic);
        this.$toolbar.find('#underlineBtn').toggleClass('active',    s.underline);
        this.$toolbar.find('#strikethroughBtn').toggleClass('active', s.strikethrough);

        // Alignment
        this.$toolbar.find('.align-btn').removeClass('active');
        this.$toolbar.find(`.align-btn[data-align="${s.align}"]`).addClass('active');

        // Color strips
        this.$toolbar.find('#bgColorBtn .color-strip').css(
            'background-color', s.bgColor === 'transparent' ? '#fff' : s.bgColor
        );
        this.$toolbar.find('#textColorBtn .color-strip').css(
            'background-color', s.textColor
        );
    }

    /**
     * Reset all toolbar controls to default / inactive state.
     * @private
     */
    _resetToolbar() {
        this.$toolbar.find('.tb-btn').removeClass('active');
        this.$toolbar.find('.color-popover').hide();
    }
}
