/*
 * Formulaire de bon de commande (bc-saisie) :
 *  - ajout / suppression de lignes (renumerotation lignes[0], lignes[1]... pour Spring)
 *  - unite de commande affichee selon l'article (paquet si conditionnement, sinon unite de stock)
 *  - article conditionne : quantite entiere, conversion en unites de stock et prix a l'unite affiches
 *  - montants de ligne et total recalcules en direct (Ariary)
 */
(function () {
    const form = document.getElementById('form-commande');
    if (!form) return;

    const corps = form.querySelector('#table-lignes tbody');
    const modele = document.getElementById('modele-ligne');
    const format = new Intl.NumberFormat('fr-FR', {minimumFractionDigits: 2, maximumFractionDigits: 2});
    const formatQte = new Intl.NumberFormat('fr-FR', {maximumFractionDigits: 3});

    const nombre = (champ) => {
        const v = parseFloat(champ && champ.value);
        return isNaN(v) ? 0 : v;
    };
    const minuscule = (texte) => (texte || '').toLowerCase();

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

    /** Unite, pas de saisie et aides de conversion d'une ligne selon l'article choisi. */
    function majLigne(tr) {
        const option = tr.querySelector('.champ-article').selectedOptions[0];
        const quantite = tr.querySelector('.champ-quantite');
        const conversion = tr.querySelector('.conversion-ligne');
        const prixStock = tr.querySelector('.prix-stock');
        const choisi = option && option.value;
        tr.querySelector('.unite-ligne').textContent = choisi ? option.dataset.unite : '—';
        conversion.textContent = '';
        prixStock.textContent = '';
        if (!choisi || option.dataset.conditionne !== 'true') {
            quantite.step = '0.001';
            return;
        }
        quantite.step = '1';
        const contenance = parseFloat(option.dataset.contenance) || 1;
        const uniteStock = minuscule(option.dataset.uniteStock);
        const q = nombre(quantite);
        conversion.textContent = q ? `= ${formatQte.format(q * contenance)} ${uniteStock}(s)` : `1 ${minuscule(option.dataset.unite)} = ${formatQte.format(contenance)} ${uniteStock}(s)`;
        const prix = nombre(tr.querySelector('.champ-prix'));
        if (prix) {
            prixStock.textContent = `soit ${format.format(prix / contenance)} / ${uniteStock}`;
        }
    }

    function recalculer() {
        let total = 0;
        corps.querySelectorAll('tr.ligne').forEach((tr) => {
            majLigne(tr);
            const montant = nombre(tr.querySelector('.champ-quantite')) * nombre(tr.querySelector('.champ-prix'));
            tr.querySelector('.montant-ligne').textContent = format.format(montant);
            total += montant;
        });
        document.getElementById('total').textContent = format.format(total);
    }

    document.getElementById('ajouter-ligne').addEventListener('click', () => {
        corps.appendChild(modele.content.cloneNode(true));
        renumeroter();
        recalculer();
        // nouvelle ligne : le curseur va dans la recherche d'article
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
