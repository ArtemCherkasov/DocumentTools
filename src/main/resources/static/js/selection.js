/**
 * selection.js — Selection management
 *
 * Bridges model selection state with DOM visual state across multiple pages.
 */

export class SelectionManager {

    constructor(model, pageView, indicators) {
        this.model      = model;
        this.pageView   = pageView;
        this.indicators = indicators;
    }

    select(id) {
        this.model.setSelected(id);
    }

    deselect() {
        this.model.clearSelection();
    }

    onSelectionChange(id) {
        this.pageView.renderAll();

        if (id !== null) {
            const block = this.model.getBlock(id);
            if (block) this.indicators.show(block);
        } else {
            this.indicators.hide();
        }
    }
}
