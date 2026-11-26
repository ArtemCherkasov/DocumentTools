/**
 * distance-indicators.js — Renders px distance labels from page edges
 *
 * Works with the multi-page layout by attaching indicators to the correct
 * page element based on the block's pageId.
 */

export class DistanceIndicators {

    /**
     * @param {PageView} pageView — needed to find the correct page element
     */
    constructor(pageView) {
        this.pageView = pageView;
    }

    /**
     * Show (or update) distance indicators for a block.
     */
    show(block) {
        this._showHorizontal(block);
        this._showVertical(block);
    }

    /**
     * Remove all distance indicators.
     */
    hide() {
        this.pageView.getContainer().find('.distance-indicator').remove();
    }

    /**
     * Get the page element for a block (active page as fallback).
     * @private
     */
    _getPageEl(block) {
        let $page = this.pageView.getPageElement(block.pageId);
        if (!$page || !$page.length) $page = this.pageView.getActivePageElement();
        return $page;
    }

    _showHorizontal(block) {
        const $page = this._getPageEl(block);
        if (!$page) return;

        let $ind = $page.find('.distance-indicator.horizontal');

        if ($ind.length === 0) {
            $ind = this._createIndicator('horizontal');
            $page.append($ind);
        }

        const length = block.x;
        const y      = block.y;
        const label  = `${Math.round(length)}px`;

        $ind.css({
            left: '0px',
            top:  y + 'px',
            width: length + 'px',
            height: '0px'
        });

        $ind.find('.ind-line').css({ width: length + 'px' });
        $ind.find('.ind-label').text(label);

        const labelWidth = label.length * 6 + 6;
        $ind.find('.ind-label').css({
            left: (length / 2 - labelWidth / 2) + 'px',
            top:  '-8px'
        });

        $ind.find('.arrow-left').css({  left: '0px',           top: '-3px' });
        $ind.find('.arrow-right').css({ left: (length - 4) + 'px', top: '-3px' });

        $ind.toggle(length > 5);
    }

    _showVertical(block) {
        const $page = this._getPageEl(block);
        if (!$page) return;

        let $ind = $page.find('.distance-indicator.vertical');

        if ($ind.length === 0) {
            $ind = this._createIndicator('vertical');
            $page.append($ind);
        }

        const length = block.y;
        const x      = block.x;
        const label  = `${Math.round(length)}px`;

        $ind.css({
            left: x + 'px',
            top:  '0px',
            width: '0px',
            height: length + 'px'
        });

        $ind.find('.ind-line').css({ height: length + 'px' });
        $ind.find('.ind-label').text(label);

        const labelHeight = label.length * 6 + 6;
        $ind.find('.ind-label').css({
            left: '-8px',
            top:  (length / 2 - labelHeight / 2) + 'px',
            transform: 'rotate(-90deg)',
            'transform-origin': 'center center'
        });

        $ind.find('.arrow-up').css({   left: '-3px', top: '0px' });
        $ind.find('.arrow-down').css({ left: '-3px', top: (length - 4) + 'px' });

        $ind.toggle(length > 5);
    }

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
