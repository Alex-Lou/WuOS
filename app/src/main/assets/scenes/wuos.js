/*
 * WuOS's few changes to Nyx's engine, after core.js and before the scenes:
 *  · the scene is the one at the end of the address (#flux), not Nyx's saved choice;
 *  · frames come one out of two (see index.html), so the quality governor
 *    counts with twice the time per frame instead of thinking the phone slow.
 */
(function () {
    'use strict';
    const NT = window.NyxNT;
    NT.saved = function () { return location.hash.slice(1); };
    NT.save = function () { /* chosen in WuOS, not here */ };
    const governor = NT.governor;
    NT.governor = function (levels, start) {
        return governor(levels.map(function (l) { return Object.assign({}, l, { every: (l.every || 1) * 2 }); }), start);
    };
})();
