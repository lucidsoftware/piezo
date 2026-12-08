(function () {
    const root = document.getElementById('group-search-root');
    const searchInput = document.getElementById('group-search-input');
    const groupListElement = document.getElementById('group-search-list');
    const emptyMessage = document.getElementById('group-search-empty');

    if (!root || !searchInput || !groupListElement || !emptyMessage) {
        return;
    }

    let searchActive = false;

    const groups = Array.from(
        groupListElement.querySelectorAll('.accordion-item'),
    ).flatMap((accordion) => {
        const collapse = accordion.querySelector('.accordion-collapse');
        const header = accordion.querySelector('.accordion-button');
        const groupLabel = header?.querySelector('.group-search-group-name');
        const itemList = accordion.querySelector('.list-group');

        if (!collapse || !groupLabel || !itemList) {
            return [];
        }

        return [
            {
                accordion: accordion,
                collapse: collapse,
                header: header,
                groupLabel: groupLabel,
                items: Array.from(
                    itemList.querySelectorAll('.group-search-item'),
                ),
                hasActiveItem: !!itemList.querySelector(
                    '.group-search-item.active',
                ),
            },
        ];
    });

    const storageKey = 'piezo-group-search';
    try {
        searchInput.value = window.sessionStorage.getItem(storageKey) || '';
    } catch (error) {
        // Searching should still work when browser storage is unavailable.
    }

    /// Persists current search query in session storage to preserve it between page reloads
    function storeQuery() {
        try {
            if (searchInput.value) {
                window.sessionStorage.setItem(storageKey, searchInput.value);
            } else {
                window.sessionStorage.removeItem(storageKey);
            }
        } catch (error) {
            // Searching should still work when browser storage is unavailable.
        }
    }

    function setExpanded(group, expanded) {
        // Keep Bootstrap's collapse element and its button synchronized. We intentionally
        // don't use the official show()/hide() methods as we don't want the animation
        group.collapse.classList.toggle('show', expanded);
        group.header.classList.toggle('collapsed', !expanded);
        group.header.setAttribute('aria-expanded', String(expanded));
    }

    function highlightMatches(label, query) {
        const name = label.textContent;
        const searchableName = name.toLowerCase();
        let matchStart = searchableName.indexOf(query);

        if (matchStart < 0) {
            clearHighlights(label);
            return false;
        }

        // Build the label text up, but with highlighting spans around the matches
        const highlightedName = document.createDocumentFragment();
        let previousEnd = 0;
        while (matchStart >= 0) {
            const matchEnd = matchStart + query.length;

            highlightedName.append(name.slice(previousEnd, matchStart));
            const highlight = document.createElement('span');
            highlight.className = 'group-search-match';
            highlight.textContent = name.slice(matchStart, matchEnd);
            highlightedName.append(highlight);

            previousEnd = matchEnd;
            matchStart = searchableName.indexOf(query, matchEnd);
        }
        highlightedName.append(name.slice(previousEnd));
        label.replaceChildren(highlightedName);
        return true;
    }

    function clearHighlights(label) {
        if (label.querySelector('.group-search-match')) {
            // Reset text to remove highlights
            label.textContent = label.textContent;
        }
    }

    /**
     * Goes through all the groups and items to find the ones that match the current search query,
     * hiding all ones that don't match.
     */
    function filterItems() {
        const query = searchInput.value.trim().toLowerCase();
        const matchedGroups = [];
        const wasSearchActive = searchActive;
        searchActive = !!query;

        if (searchActive !== wasSearchActive) {
            root.classList.toggle('group-search-active', searchActive);
        }

        groups.forEach((group) => {
            if (!searchActive) {
                clearHighlights(group.groupLabel);
                group.items.forEach((item) => {
                    item.hidden = false;
                    item.classList.remove('group-search-group-only');
                    clearHighlights(item);
                });

                group.accordion.hidden = false;
                if (wasSearchActive) {
                    setExpanded(group, group.hasActiveItem);
                }
                return;
            }

            let hasMatchingItem = false;

            const groupNameMatches = highlightMatches(group.groupLabel, query);

            group.items.forEach((item) => {
                const itemMatches = highlightMatches(item, query);

                hasMatchingItem ||= itemMatches;

                item.hidden = !groupNameMatches && !itemMatches;
                item.classList.toggle(
                    'group-search-group-only',
                    groupNameMatches && !itemMatches,
                );
            });

            // We include groups that either match in name or have an item that matches
            const groupMatches = groupNameMatches || hasMatchingItem;
            group.accordion.hidden = !groupMatches;

            if (groupMatches) {
                matchedGroups.push({
                    group: group,
                    hasMatchingItem: hasMatchingItem,
                });
            }
        });

        matchedGroups.forEach((match) => {
            // Collapse groups by default if they only match the name and don't have any matching items.
            // Unless it contains the currently selected item or is the only matching group.
            setExpanded(
                match.group,
                match.hasMatchingItem ||
                    match.group.hasActiveItem ||
                    matchedGroups.length === 1,
            );
        });

        emptyMessage.hidden = !searchActive || matchedGroups.length > 0;
    }

    searchInput.addEventListener('input', () => {
        storeQuery();
        filterItems();
    });
    searchInput.addEventListener('keydown', (event) => {
        if (event.key === 'Escape') {
            searchInput.value = '';
            storeQuery();
            filterItems();
        }
    });

    filterItems();
})();
