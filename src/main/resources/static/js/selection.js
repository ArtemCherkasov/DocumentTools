/**
 * selection.js — Selection management
 *
 * Bridges model selection state with DOM visual state.  When selection
 * changes, this module updates CSS classes and triggers handle/indicator
 * visibility through the PageView and DistanceIndicators.
 */

export class SelectionManager {

    /**
     * @param {DocumentModel}      model
     * @param {PageView}           pageView
     * @param {DistanceIndicators} indicators
     */
    constructor(model, pageView, indicators) {
        this.model     = model;
        this.pageView  = pageView;
        this.indicators = indicators;
    }

    /**
     * Select a block by id.
     * @param {number} id
     */
    select(id) {
        this.model.setSelected(id);
    }

    /** Deselect all blocks. */
    deselect() {
        this.model.clearSelection();
    }

    /**
     * Called when the model emits a 'select' event.
     * Re-renders blocks (to toggle .selected + handles) and shows/hides
     * the distance indicators for the newly-selected block.
     * @param {number|null} id
     */
    onSelectionChange(id) {
        // Re-render all blocks so .selected class + handles update
        this.pageView.renderAll();

        if (id !== null) {
            const block = this.model.getBlock(id);
            if (block) this.indicators.show(block);
        } else {
            this.indicators.hide();
        }
    }
}
