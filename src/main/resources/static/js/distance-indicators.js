/**
 * distance-indicators.js �� Renders px distance labels from page edges
 *
 * When a block is selected, two indicators appear:
 *   - Horizontal: from page left edge (x=0) to block left edge, labeled "{x}px"
 *   - Vertical:   from page top  edge (y=0) to block top  edge, labeled "{y}px"
 *
 * Indicators are light gray dashed lines with arrowheads, matching the
 * reference design.  They update live during drag and resize.
 */

export class DistanceIndicators {

    /**
     * @param {jQuery} $page — jQuery-wrapped #page element
     */
    constructor($page) {
        this.$page = $page;
    }

    /**
     * Show (or update) distance indicators for a block.
     * @param {Object} block
     */
    show(block) {
        this._showHorizontal(block);
        this._showVertical(block);
    }

    /**
     * Remove all distance indicators.
     */
    hide() {
        this.$page.find('.distance-indicator').remove();
    }

    /**
     * Horizontal indicator: spans from x=0 to x=block.x at y=block.y
     * @private
     */
    _showHorizontal(block) {
        let $ind = this.$page.find('.distance-indicator.horizontal');

        if ($ind.length === 0) {
            $ind = this._createIndicator('horizontal');
            this.$page.append($ind);
        }

        const length = block.x;
        const y      = block.y;
        const label  = `${Math.round(length)}px`;

        // Position the container
        $ind.css({
            left: '0px',
            top:  y + 'px',
            width: length + 'px',
            height: '0px'
        });

        // Update line (dashed border-top) and label
        $ind.find('.ind-line').css({ width: length + 'px' });
        $ind.find('.ind-label').text(label);

        // Position label at center
        const labelWidth = label.length * 6 + 6; // approximate
        $ind.find('.ind-label').css({
            left: (length / 2 - labelWidth / 2) + 'px',
            top:  '-8px'
        });

        // Arrowheads
        $ind.find('.arrow-left').css({  left: '0px',           top: '-3px' });
        $ind.find('.arrow-right').css({ left: (length - 4) + 'px', top: '-3px' });

        // Hide if distance is negligible
        $ind.toggle(length > 5);
    }

    /**
     * Vertical indicator: spans from y=0 to y=block.y at x=block.x
     * @private
     */
    _showVertical(block) {
        let $ind = this.$page.find('.distance-indicator.vertical');

        if ($ind.length === 0) {
            $ind = this._createIndicator('vertical');
            this.$page.append($ind);
        }

        const length = block.y;
        const x      = block.x;
        const label  = `${Math.round(length)}px`;

        // Position the container
        $ind.css({
            left: x + 'px',
            top:  '0px',
            width: '0px',
            height: length + 'px'
        });

        // Update line (dashed border-left) and label
        $ind.find('.ind-line').css({ height: length + 'px' });
        $ind.find('.ind-label').text(label);

        // Position label at center, rotated
        const labelHeight = label.length * 6 + 6;
        $ind.find('.ind-label').css({
            left: '-8px',
            top:  (length / 2 - labelHeight / 2) + 'px',
            transform: 'rotate(-90deg)',
            'transform-origin': 'center center'
        });

        // Arrowheads
        $ind.find('.arrow-up').css({   left: '-3px', top: '0px' });
        $ind.find('.arrow-down').css({ left: '-3px', top: (length - 4) + 'px' });

        // Hide if distance is negligible
        $ind.toggle(length > 5);
    }

    /**
     * Create a distance indicator DOM element with line, label, and arrows.
     * @private
     */
    _createIndicator(orientation) {
        const $ind = $('<div>')
            .addClass('distance-indicator')
            .addClass(orientation);

        $ind.append($('<div>').addClass('ind-line'));

        if (orientation === 'horizontal') {
            $ind.append($('<div>').addClass('arrow-left'));
            $ind.append($('<div>').addClass('arrow-right'));
        } else {
            $ind.append($('<div>').addClass('arrow-up'));
            $ind.append($('<div>').addClass('arrow-down'));
        }

        $ind.append($('<div>').addClass('ind-label'));

        return $ind;
    }
}
