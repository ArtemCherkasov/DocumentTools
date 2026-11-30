/* Redirect the compact landing header to the home page */
(function () {
    'use strict';
    document.addEventListener('DOMContentLoaded', function () {
        var header = document.querySelector('.landing-header');
        if (header) {
            header.addEventListener('click', function () {
                window.location.href = 'index.html';
            });
        }
    });
})();
