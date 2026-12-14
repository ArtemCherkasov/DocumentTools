/**
 * block-renderer.js — Translates model blocks into DOM elements
 *
 * Handles creation, geometry updates, style application, handle rendering,
 * table rendering, opacity, editable enforcement, and text synchronisation.
 */

const HANDLE_DIRECTIONS = ['nw', 'n', 'ne', 'e', 'se', 's', 'sw', 'w'];

export class BlockRenderer {

    /**
     * @param {jQuery} $page — jQuery-wrapped page element
     */
    constructor($page) {
        this.$page = $page;
    }

    /**
     * Render (or update) a single block in the DOM.
     */
    renderBlock(block, isSelected, isEditing = false) {
        let $el = this.$page.find(`.block[data-block-id="${block.id}"]`);

        if ($el.length === 0) {
            $el = this._createBlockEl(block);
            this.$page.append($el);
        }

        this.applyGeometry($el, block);
        this.applyStyle($el, block.style);
        this.applyOpacity($el, block);
        this.syncText($el, block, isEditing);

        // Editable enforcement
        const editable = block.editable !== false;
        $el.toggleClass('block-locked', !editable);

        // Selection + handles
        $el.toggleClass('selected', isSelected);
        $el.toggleClass('editing', isEditing);

        if (isSelected && !isEditing && editable) {
            this.renderHandles($el);
        } else {
            $el.find('.resize-handle').remove();
        }

        return $el;
    }

    _createBlockEl(block) {
        const $el = $('<div>')
            .addClass('block')
            .attr('data-block-id', block.id)
            .attr('data-page-id', block.pageId);

        if (block.type === 'image') {
            $el.addClass('image-block');
            $el.append($('<img>'));
        } else if (block.type === 'table') {
            $el.addClass('table-block');
            this._renderTableContent($el, block);
        }

        return $el;
    }

    applyGeometry($el, block) {
        $el.css({
            left:      block.x + 'px',
            top:       block.y + 'px',
            width:     block.width + 'px',
            height:    block.height + 'px',
            'z-index': block.zIndex || 1
        });
    }

    applyStyle($el, style) {
        const decorations = [];
        if (style.underline)     decorations.push('underline');
        if (style.strikethrough) decorations.push('line-through');

        $el.css({
            'font-family':      style.fontFamily,
            'font-size':        style.fontSize + 'px',
            'font-weight':      style.bold ? '700' : '400',
            'font-style':       style.italic ? 'italic' : 'normal',
            'text-decoration':  decorations.join(' ') || 'none',
            'text-align':       style.align,
            'line-height':      style.lineSpacing,
            'background-color': style.bgColor === 'transparent' ? 'transparent' : style.bgColor,
            'color':            style.textColor
        });
    }

    applyOpacity($el, block) {
        const opacity = (block.opacity ?? 100) / 100;
        $el.css('opacity', opacity);
    }

    syncText($el, block, isEditing = false) {
        if (block.type === 'image') {
            $el.find('img').attr('src', block.src || '');
            return;
        }
        if (block.type === 'table') {
            if (isEditing) return;
            // Skip rebuilding the table on pure geometry updates (e.g. drag)
            if ($el.data('tableSignature') !== this._tableSignature(block)) {
                this._renderTableContent($el, block);
            }
            return;
        }
        if (isEditing) return;
        $el.text(block.text || '');
    }

    /**
     * Render table content (rows, cols, cells, borders).
     * @private
     */
    _tableSignature(block) {
        const style = block.style || {};
        return JSON.stringify([
            block.rows, block.cols, block.borderWidth,
            block.columnRatios, block.rowRatios, block.cells,
            style.fontFamily, style.fontSize, style.bold, style.italic, style.textColor, style.align
        ]);
    }

    _renderTableContent($el, block) {
        $el.empty();
        $el.data('tableSignature', this._tableSignature(block));

        const rows = block.rows || 1;
        const cols = block.cols || 1;
        const borderWidth = block.borderWidth ?? 1;
        const colRatios = block.columnRatios || [];
        const rowRatios = block.rowRatios || [];
        const cells = block.cells || [];

        const $table = $('<table>').addClass('block-table');

        // Apply border style
        const borderCss = borderWidth > 0
            ? `${borderWidth}px solid #999`
            : 'none';
        $table.css('border-collapse', 'collapse');

        for (let r = 0; r < rows; r++) {
            const $tr = $('<tr>');
            const rowH = (rowRatios[r] || (1 / rows)) * 100;

            for (let c = 0; c < cols; c++) {
                const idx = r * cols + c;
                const cell = cells[idx] || { text: '', style: {} };
                const colW = (colRatios[c] || (1 / cols)) * 100;

                const $td = $('<td>')
                    .addClass('block-table-cell')
                    .attr('data-row', r)
                    .attr('data-col', c)
                    .text(cell.text || '');

                $td.css({
                    'border': borderCss,
                    'width':  colW + '%',
                    'height': rowH + '%'
                });

                // Apply cell style
                const s = cell.style || block.style || {};
                if (s.fontFamily)  $td.css('font-family', s.fontFamily);
                if (s.fontSize)    $td.css('font-size', s.fontSize + 'px');
                if (s.bold)        $td.css('font-weight', '700');
                if (s.italic)      $td.css('font-style', 'italic');
                if (s.textColor)   $td.css('color', s.textColor);
                if (s.align)       $td.css('text-align', s.align);

                $tr.append($td);
            }
            $table.append($tr);
        }

        $el.append($table);

        // Border strips: dragging them moves the table without blocking cell editing
        ['n', 'e', 's', 'w'].forEach(side => {
            $el.append(
                $('<div>')
                    .addClass('table-drag-edge')
                    .addClass('edge-' + side)
                    .attr('data-edge', side)
            );
        });
    }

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

    removeBlockEl(id) {
        this.$page.find(`.block[data-block-id="${id}"]`).remove();
    }

    clearAll() {
        this.$page.find('.block').remove();
    }

    getBlockEl(id) {
        return this.$page.find(`.block[data-block-id="${id}"]`);
    }
}

export { HANDLE_DIRECTIONS };
