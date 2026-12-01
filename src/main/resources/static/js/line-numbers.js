/**
 * line-numbers.js — adds a line-number gutter to the #output textarea.
 * Shared by JSON and XML formatter pages.
 */
(function () {
    'use strict';

    document.addEventListener('DOMContentLoaded', function () {
        var textarea = document.getElementById('output');
        if (!textarea) return;

        var gutter = document.createElement('div');
        gutter.className = 'line-numbers';

        var wrapper = document.createElement('div');
        wrapper.className = 'line-number-wrapper';

        textarea.parentNode.insertBefore(wrapper, textarea);
        wrapper.appendChild(gutter);
        wrapper.appendChild(textarea);

        function update() {
            var count = textarea.value.split('\n').length;
            var nums = [];
            for (var i = 1; i <= count; i++) {
                nums.push(i);
            }
            gutter.textContent = nums.join('\n');
        }

        function syncScroll() {
            gutter.scrollTop = textarea.scrollTop;
        }

        textarea.addEventListener('input', update);
        textarea.addEventListener('scroll', syncScroll);

        // Catch programmatic value changes (beautify, minify, escape, unescape)
        var desc = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value');
        if (desc && desc.set) {
            Object.defineProperty(textarea, 'value', {
                get: desc.get,
                set: function (v) {
                    desc.set.call(this, v);
                    this.scrollLeft = 0;
                    update();
                    syncScroll();
                },
                configurable: true
            });
        }

        update();
        syncScroll();
    });
})();
