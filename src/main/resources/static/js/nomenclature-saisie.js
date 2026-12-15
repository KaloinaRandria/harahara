/*
 * Saisie d'une nomenclature (nomenclature-saisie) :
 *  - ajout / suppression de matieres (renumerotation lignes[0], lignes[1]... pour Spring)
 *  - unite de la matiere choisie, cout au CMUP actuel et total en direct
 */
(function () {
    const form = document.getElementById('form-nomenclature');
    if (!form) return;

    const corps = form.querySelector('#table-lignes tbody');
    const modele = document.getElementById('modele-ligne');
    const format = new Intl.NumberFormat('fr-FR', {minimumFractionDigits: 2, maximumFractionDigits: 2});

    /** Redonne a chaque champ le nom attendu par Spring : lignes[i].quantite, etc. */
    function renumeroter() {
        corps.querySelectorAll('tr.ligne').forEach((tr, i) => {
            tr.querySelectorAll('select, input').forEach((champ) => {
                const nom = champ.dataset.champ || (champ.name.match(/\.(\w+)$/) || [])[1];
                if (!nom) return;
                champ.dataset.champ = nom;
                champ.name = `lignes[${i}].${nom}`;
                champ.id = `lignes${i}.${nom}`;
            });
        });
    }

    function recalculer() {
        let total = 0, complet = true;
        corps.querySelectorAll('tr.ligne').forEach((tr) => {
            const option = tr.querySelector('.champ-article').selectedOptions[0];
            const choisi = option && option.value;
            tr.querySelector('.unite-ligne').textContent = choisi ? option.dataset.unite : '—';
            const cmup = choisi ? parseFloat(option.dataset.cmup) : 0;
            const cout = cmup * (parseFloat(tr.querySelector('.champ-quantite').value) || 0);
            // jamais en stock : cout inconnu
            if (isNaN(cout)) complet = false; else total += cout;
            tr.querySelector('.montant-ligne').textContent = isNaN(cout) ? 'inconnu' : format.format(cout);
        });
        document.getElementById('total').textContent = complet ? format.format(total) : '—';
    }

    document.getElementById('ajouter-ligne').addEventListener('click', () => {
        corps.appendChild(modele.content.cloneNode(true));
        renumeroter();
        recalculer();
        const select = corps.querySelector('tr.ligne:last-child .champ-article');
        const liste = window.ListeRecherchable ? window.ListeRecherchable.activer(select) : null;
        (liste || select).focus();
    });

    corps.addEventListener('click', (e) => {
        const bouton = e.target.closest('.supprimer-ligne');
        if (!bouton) return;
        bouton.closest('tr').remove();
        renumeroter();
        recalculer();
    });
    corps.addEventListener('input', recalculer);
    corps.addEventListener('change', recalculer);

    renumeroter();
    recalculer();
})();
