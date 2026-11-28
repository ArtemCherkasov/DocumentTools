/* Landing page logic */
(function () {
    'use strict';

    document.addEventListener('DOMContentLoaded', function () {
        var modal = document.getElementById('toolsModal');

        function openModal() { if (modal) modal.removeAttribute('hidden'); }
        function closeModal() { if (modal) modal.setAttribute('hidden', ''); }

        document.body.addEventListener('click', function (e) {
            var btn = e.target.closest('[data-target], [data-action]');
            if (btn) {
                var target = btn.getAttribute('data-target');
                var action = btn.getAttribute('data-action');
                if (target) { window.location.href = target; return; }
                if (action === 'open-tools-modal') { openModal(); return; }
            }

            if (e.target.classList && e.target.classList.contains('modal-close')) {
                closeModal();
                return;
            }
            if (modal && !modal.hasAttribute('hidden') && e.target === modal) {
                closeModal();
            }
        });

        document.addEventListener('keydown', function (e) {
            if (e.key === 'Escape') closeModal();
        });
    });
})();
