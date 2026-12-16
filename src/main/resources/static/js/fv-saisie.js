/*
 * Saisie d'une facture de vente (fv-saisie) :
 *  - ajout / suppression de lignes (renumerotation lignes[0], lignes[1]... pour Spring)
 *  - choix « Pièce / Paquet de N » par ligne, seulement si l'article a un conditionnement
 *  - prix catalogue selon l'unite choisie, conversion « = 200 pièce(s) », paquet entier
 *  - remise deduite du prix negocie (vide = prix catalogue), montants et totaux en direct
 *    (TVA sur le total HT, arrondie a l'Ariary comme sur la facture)
 *  - entrepot : window.STOCKS[entrepot][article] donne le stock affiche et les alertes
 *  - alertes remise > plafond et quantite > stock (pieces et paquets d'un meme article cumules)
 * Le serveur recalcule tout : ceci n'est qu'un apercu.
 */
(function () {
    const form = document.getElementById('form-vente');
    if (!form) return;

    const corps = form.querySelector('#table-lignes tbody');
    const modele = document.getElementById('modele-ligne');
    const stocks = window.STOCKS || {};
    const entrepot = form.querySelector('#entrepotId');
    const tva = parseFloat(form.dataset.tva) || 0;
    const remiseMax = parseFloat(form.dataset.remiseMax) || 0;
    const fmt = new Intl.NumberFormat('fr-FR', {minimumFractionDigits: 2, maximumFractionDigits: 2});
    const fmtQte = new Intl.NumberFormat('fr-FR', {maximumFractionDigits: 3});
    const nombre = (c) => { const v = parseFloat(c && c.value); return isNaN(v) ? 0 : v; };
    const decimal = (texte) => { const v = parseFloat(texte); return isNaN(v) ? null : v; };
    const minuscule = (texte) => (texte || '').toLowerCase();

    const disponible = (articleId) => decimal((stocks[entrepot.value] || {})[articleId]) ?? 0;

    /** Stock de l'entrepot choisi dans le detail des listes d'articles (et dans le modele de ligne). */
    function majDetails() {
        [...corps.querySelectorAll('select.champ-article'), modele.content.querySelector('select.champ-article')].forEach((select) => {
            const liste = select.tomselect;
            [...select.options].filter((o) => o.value).forEach((o) => {
                o.dataset.detail = `Stock ${fmtQte.format(disponible(o.value))} ${minuscule(o.dataset.unite)} · ${o.dataset.info}`;
                if (liste && liste.options[o.value]) liste.options[o.value].detail = o.dataset.detail;
            });
            if (liste) liste.clearCache();
        });
    }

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

    /** Libelles et disponibilite du choix d'unite selon l'article ; renvoie true si vendu au paquet. */
    function majUnite(tr, option) {
        const select = tr.querySelector('.champ-unite');
        const [optUnite, optPaquet] = select.options;
        const choisi = option && option.value;
        const conditionne = choisi && option.dataset.contenance;
        optUnite.textContent = choisi ? option.dataset.unite : 'Unité';
        optPaquet.textContent = conditionne
            ? `${option.dataset.unitePaquet} de ${fmtQte.format(decimal(option.dataset.contenance))}`
            : 'Conditionnement';
        optPaquet.disabled = !conditionne;
        if (!conditionne) select.value = 'false';
        select.disabled = !conditionne;
        // un select desactive n'est pas envoye : la valeur false est alors celle par defaut cote serveur
        return conditionne && select.value === 'true';
    }

    function recalculer() {
        let totalHt = 0, controle = false;
        const demandes = {};   // article -> quantite demandee en unites de stock
        corps.querySelectorAll('tr.ligne').forEach((tr) => {
            const option = tr.querySelector('.champ-article').selectedOptions[0];
            const choisi = option && option.value;
            const paquet = majUnite(tr, option);
            const contenance = paquet ? decimal(option.dataset.contenance) : 1;
            const prix = !choisi ? null : decimal(paquet ? option.dataset.prixPaquet : option.dataset.prix);
            const stock = choisi ? disponible(option.value) : null;
            const champQte = tr.querySelector('.champ-quantite');
            const qte = nombre(champQte);
            champQte.step = paquet ? '1' : '0.001';

            const champNegocie = tr.querySelector('.champ-prix-negocie');
            const saisi = champNegocie.value.trim() === '' ? null : parseFloat(champNegocie.value);
            const negocie = saisi !== null && !isNaN(saisi) && saisi > 0 ? saisi : null;
            const auDessus = prix !== null && negocie !== null && negocie > prix;
            const net = prix === null ? 0 : (negocie !== null && negocie < prix ? Math.round(negocie * 100) / 100 : prix);
            // meme calcul que le serveur : arrondi au centieme superieur
            const remise = prix === null || prix <= 0 || net >= prix ? 0
                : Math.min(100, Math.ceil((prix - net) * 10000 / prix - 1e-9) / 100);

            tr.querySelector('.prix').textContent = prix === null ? '—' : fmt.format(prix);
            champNegocie.classList.toggle('is-invalid', auDessus);
            champNegocie.title = auDessus ? 'Le prix négocié ne peut pas dépasser le prix catalogue' : '';
            const celRemise = tr.querySelector('.remise');
            celRemise.textContent = remise > 0 ? fmtQte.format(remise) + ' %' : '—';
            celRemise.classList.toggle('text-warning-emphasis', remise > remiseMax);
            celRemise.classList.toggle('fw-semibold', remise > remiseMax);

            const uniteStock = choisi ? minuscule(option.dataset.unite) : '';
            tr.querySelector('.stock').textContent = stock === null ? '—' : `${fmtQte.format(stock)} ${uniteStock}`;
            const conversion = tr.querySelector('.conversion-ligne');
            conversion.textContent = paquet && qte ? `= ${fmtQte.format(qte * contenance)} ${uniteStock}(s)` : '';
            const nonEntier = paquet && qte && !Number.isInteger(qte);
            champQte.classList.toggle('is-invalid', !!nonEntier);
            champQte.title = nonEntier ? 'Un paquet se vend entier' : '';

            const montant = net * qte;
            tr.querySelector('.montant').textContent = fmt.format(montant);
            totalHt += montant;
            controle = controle || remise > remiseMax;
            if (choisi) {
                demandes[option.value] = (demandes[option.value] || 0) + qte * contenance;
            }
        });

        // stock : pieces et paquets d'un meme article sont cumules
        const enManque = new Set(Object.keys(demandes).filter((id) => demandes[id] > disponible(id) + 1e-9));
        corps.querySelectorAll('tr.ligne').forEach((tr) => {
            const option = tr.querySelector('.champ-article').selectedOptions[0];
            const manque = option && enManque.has(option.value);
            const cel = tr.querySelector('.stock');
            cel.classList.toggle('text-danger', !!manque);
            cel.classList.toggle('fw-semibold', !!manque);
        });

        const ht = Math.round(totalHt);
        const montantTva = Math.round(ht * tva / 100);
        document.getElementById('total-ht').textContent = fmt.format(ht);
        document.getElementById('total-tva').textContent = fmt.format(montantTva);
        document.getElementById('total-ttc').textContent = fmt.format(ht + montantTva);
        document.getElementById('alerte-controle').classList.toggle('d-none', !controle);
        document.getElementById('alerte-stock').classList.toggle('d-none', enManque.size === 0);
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

    // un select d'unite desactive n'est pas envoye : on le reactive juste avant l'envoi
    form.addEventListener('submit', () => {
        form.querySelectorAll('.champ-unite:disabled').forEach((s) => { s.disabled = false; });
    });

    entrepot.addEventListener('change', () => { majDetails(); recalculer(); });
    corps.addEventListener('input', recalculer);
    corps.addEventListener('change', recalculer);
    renumeroter();
    majDetails();
    recalculer();
})();
