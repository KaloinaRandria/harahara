/*
 * Retour de l'ouvrier (of-cloture) : consommation, ecart par matiere et cout de revient en direct.
 * Le motif n'est demande que s'il y a un ecart. Le serveur recalcule tout : ceci n'est qu'un apercu.
 */
(function () {
    const form = document.getElementById('form-cloture');
    if (!form) return;

    const montant = new Intl.NumberFormat('fr-FR', {minimumFractionDigits: 2, maximumFractionDigits: 2});
    const qte = new Intl.NumberFormat('fr-FR', {maximumFractionDigits: 3});
    const nombre = (v) => { const n = parseFloat(v); return isNaN(n) ? 0 : n; };
    const arrondi = (n) => Math.round((n + Number.EPSILON) * 1000) / 1000;
    const valeur = (id) => nombre(form.querySelector(id).value);

    function recalculer() {
        const bonne = valeur('#quantiteBonne');
        const produite = bonne + valeur('#quantiteRatee');
        let matieres = 0;
        form.querySelectorAll('tr.ligne').forEach((tr) => {
            const consomme = arrondi(nombre(tr.dataset.remise) - nombre(tr.querySelector('.champ-rendue').value));
            const theorique = arrondi(nombre(tr.dataset.parUnite) * produite);
            const ecart = arrondi(consomme - theorique);
            tr.querySelector('.consomme').textContent = qte.format(consomme);
            tr.querySelector('.theorique').textContent = qte.format(theorique);
            const cellule = tr.querySelector('.ecart');
            cellule.textContent = (ecart > 0 ? '+' : '') + qte.format(ecart);
            cellule.classList.toggle('text-danger', ecart > 0);
            cellule.classList.toggle('text-success', ecart < 0);
            const motif = tr.querySelector('.champ-motif');
            motif.disabled = ecart === 0;
            if (ecart === 0) motif.value = '';
            matieres += consomme * nombre(tr.dataset.cout);
        });
        const mo = valeur('#mainOeuvre');
        document.getElementById('cout-matieres').textContent = montant.format(matieres);
        document.getElementById('cout-mo').textContent = montant.format(mo);
        document.getElementById('cout-total').textContent = montant.format(matieres + mo);
        document.getElementById('cout-revient').textContent =
            bonne > 0 ? `${montant.format((matieres + mo) / bonne)} MGA` : '— (aucune pièce bonne)';
    }

    form.addEventListener('input', recalculer);
    recalculer();
})();
