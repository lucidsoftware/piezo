(function () {
    const root = document.getElementById('group-search-root');
    const searchInput = document.getElementById('group-search-input');
    const groupListElement = document.getElementById('group-search-list');
    const emptyMessage = document.getElementById('group-search-empty');

    if (!root || !searchInput || !groupListElement || !emptyMessage) {
        return;
    }

    let searchActive = false;
    let waitingForTransition = false;

    const groups = Array.from(
        groupListElement.querySelectorAll('.accordion-item'),
    ).flatMap((accordion) => {
        const collapse = accordion.querySelector('.accordion-collapse');
        const header = accordion.querySelector('.group-search-group-name');
        const itemList = accordion.querySelector('.list-group');

        if (!collapse || !header || !itemList) {
            return [];
        }

        return [
            {
                accordion: accordion,
                collapse: collapse,
                header: header,
                itemList: itemList,
                items: Array.from(
                    itemList.querySelectorAll('.group-search-item'),
                ),
                parent: collapse.getAttribute('data-bs-parent'),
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
        // Keep Bootstrap's collapse element and its button synchronized.
        group.collapse.classList.toggle('show', expanded);
        group.header.classList.toggle('collapsed', !expanded);
        group.header.setAttribute('aria-expanded', String(expanded));
    }

    function setSearchMode(active) {
        root.classList.toggle('group-search-active', active);

        groups.forEach((group) => {
            const bootstrapCollapse = window.bootstrap && window.bootstrap.Collapse;
            const instance = bootstrapCollapse && bootstrapCollapse.getInstance(group.collapse);

            // Collapse instances cache their parent when they are created.
            // Recreate them on the next click with the new mode's setting.
            if (instance) {
                instance.dispose();
            }

            if (active) {
                // Without a shared parent, Bootstrap animates each search
                // result independently instead of closing its siblings.
                group.collapse.removeAttribute('data-bs-parent');
            } else if (group.parent !== null) {
                group.collapse.setAttribute('data-bs-parent', group.parent);
            }
        });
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

        if (searchActive && !wasSearchActive) {
            setSearchMode(true);
        } else if (!searchActive && wasSearchActive) {
            setSearchMode(false);
        }

        groups.forEach((group) => {
            if (!searchActive) {
                group.items.forEach((item) => {
                    item.hidden = false;
                    item.classList.remove('group-search-group-only');
                    item.classList.remove('order-first');
                });

                group.accordion.hidden = false;
                if (wasSearchActive) {
                    setExpanded(group, group.hasActiveItem);
                }
                return;
            }

            const matchingItems = [];

            const groupNameMatches = group.header.textContent
                .toLowerCase()
                .includes(query);

            group.items.forEach((item) => {
                const itemMatches = item.textContent
                    .toLowerCase()
                    .includes(query);

                if (itemMatches) {
                    matchingItems.push(item);
                }

                item.hidden = !groupNameMatches && !itemMatches;
                item.classList.toggle(
                    'order-first',
                    groupNameMatches && itemMatches,
                );
                item.classList.toggle(
                    'group-search-group-only',
                    groupNameMatches && !itemMatches,
                );
            });

            // We include groups that either match in name or have an item that matches
            const groupMatches = groupNameMatches || matchingItems.length > 0;
            group.accordion.hidden = !groupMatches;

            if (groupMatches) {
                matchedGroups.push({
                    group: group,
                    matchingItems: matchingItems.length,
                });
            }
        });

        matchedGroups.forEach((match) => {
            // Collapse groups by default if they only match the name and don't have any matching items.
            // Unless it contains the currently selected item or is the only matching group.
            setExpanded(
                match.group,
                match.matchingItems > 0 ||
                    match.group.hasActiveItem ||
                    matchedGroups.length === 1,
            );
        });

        emptyMessage.hidden = !searchActive || matchedGroups.length > 0;
    }

    /**
     * If there's a group currently collapsing/expanding, wait for it to finish. Otherwise, immediately
     * process the filter request.
     *
     * The main reason we wait is to ensure the `.dispose` when switching the search mode doesn't happen
     * while Bootstrap has an active reference to the animating group
     */
    function scheduleFilterItems() {
        const transitioningGroup = groups.find((group) =>
            group.collapse.classList.contains('collapsing'),
        );

        if (!transitioningGroup) {
            waitingForTransition = false;
            filterItems();
            return;
        }

        if (waitingForTransition) {
            return;
        }

        waitingForTransition = true;

        const resumeFiltering = () => {
            transitioningGroup.collapse.removeEventListener(
                'shown.bs.collapse',
                resumeFiltering,
            );
            transitioningGroup.collapse.removeEventListener(
                'hidden.bs.collapse',
                resumeFiltering,
            );
            window.setTimeout(() => {
                waitingForTransition = false;
                scheduleFilterItems();
            }, 0);
        };

        // Wait until Bootstrap fires its completion event, then resume on the
        // next task so its transition callback has fully returned.
        transitioningGroup.collapse.addEventListener(
            'shown.bs.collapse',
            resumeFiltering,
        );
        transitioningGroup.collapse.addEventListener(
            'hidden.bs.collapse',
            resumeFiltering,
        );
    }

    searchInput.addEventListener('input', () => {
        storeQuery();
        scheduleFilterItems();
    });
    searchInput.addEventListener('keydown', (event) => {
        if (event.key === 'Escape') {
            searchInput.value = '';
            storeQuery();
            scheduleFilterItems();
        }
    });

    scheduleFilterItems();
})();
