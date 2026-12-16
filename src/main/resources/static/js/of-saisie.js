/*
 * Saisie d'un ordre de fabrication (of-saisie). window.RECETTES : matieres par produit ;
 * window.STOCKS[entrepot][article] : quantites disponibles.
 *  - choix du produit : une ligne par matiere de sa nomenclature
 *  - quantite prevue : besoins recalcules ; la quantite a remettre suit tant qu'elle n'a pas
 *    ete ajustee a la main
 *  - alerte si le stock de l'entrepot choisi est insuffisant (le refus, lui, se fait a la validation)
 */
(function () {
    const form = document.getElementById('form-ordre');
    if (!form) return;

    const recettes = window.RECETTES || {};
    const produit = form.querySelector('#articleId');
    const quantite = form.querySelector('#quantitePrevue');
    const entrepot = form.querySelector('#entrepotId');
    const corps = form.querySelector('#table-matieres tbody');
    const modele = document.getElementById('modele-matiere');
    const format = new Intl.NumberFormat('fr-FR', {maximumFractionDigits: 3});
    const nombre = (v) => { const n = parseFloat(v); return isNaN(n) ? 0 : n; };
    const arrondi = (n) => Math.round((n + Number.EPSILON) * 1000) / 1000;
    const stock = (m) => nombre(((window.STOCKS || {})[entrepot.value] || {})[m && m.articleId]);
    const recette = () => recettes[produit.value] || [];
    const besoin = (m) => arrondi(nombre(m.parUnite) * nombre(quantite.value));

    function remplir(tr, m) {
        tr.querySelector('.nom').textContent = `${m.reference} ${m.designation}`;
        tr.querySelector('.par-unite').textContent = format.format(m.parUnite);
        tr.querySelector('.unite').textContent = m.unite;
        tr.matiere = m;
    }

    function construire() {
        corps.querySelectorAll('tr.ligne').forEach((tr) => tr.remove());
        recette().forEach((m, i) => {
            corps.appendChild(modele.content.cloneNode(true));
            const tr = corps.lastElementChild;
            const article = tr.querySelector('.champ-article');
            article.name = `lignes[${i}].articleId`;
            article.value = m.articleId;
            tr.querySelector('.champ-remise').name = `lignes[${i}].quantiteRemise`;
            remplir(tr, m);
        });
        recalculer();
    }

    function recalculer() {
        const option = produit.selectedOptions[0];
        document.getElementById('unite-produit').textContent = option && option.value ? option.dataset.unite : '—';
        const lignes = corps.querySelectorAll('tr.ligne');
        corps.querySelector('tr.vide').hidden = lignes.length > 0;
        lignes.forEach((tr) => {
            if (!tr.matiere) return;
            const b = besoin(tr.matiere);
            const champ = tr.querySelector('.champ-remise');
            tr.querySelector('.stock').textContent = format.format(stock(tr.matiere));
            tr.querySelector('.besoin').textContent = format.format(b);
            if (!tr.dataset.ajustee) champ.value = b > 0 ? b : '';
            const manque = nombre(champ.value) > stock(tr.matiere);
            tr.querySelector('.alerte-stock').textContent = manque ? 'Stock insuffisant' : '';
        });
    }

    corps.addEventListener('input', (e) => {
        if (!e.target.classList.contains('champ-remise')) return;
        // champ vide : on revient au calcul automatique au prochain changement de quantite
        const tr = e.target.closest('tr');
        if (e.target.value === '') delete tr.dataset.ajustee; else tr.dataset.ajustee = 'true';
        const manque = nombre(e.target.value) > stock(tr.matiere);
        tr.querySelector('.alerte-stock').textContent = manque ? 'Stock insuffisant' : '';
    });
    produit.addEventListener('change', construire);
    quantite.addEventListener('input', recalculer);
    entrepot.addEventListener('change', recalculer);

    // Lignes envoyees par le serveur (modification, erreur) : gardees avec leurs quantites saisies
    const existantes = [...corps.querySelectorAll('tr.ligne')];
    if (existantes.length === 0) {
        construire();
    } else {
        existantes.forEach((tr) => {
            const m = recette().find((x) => String(x.articleId) === tr.querySelector('.champ-article').value);
            if (!m) return;
            remplir(tr, m);
            if (nombre(tr.querySelector('.champ-remise').value) !== besoin(m)) tr.dataset.ajustee = 'true';
        });
        recalculer();
    }
})();
