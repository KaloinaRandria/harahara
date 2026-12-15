/*
 * Formulaire de reception (br-saisie) : pour un article conditionne, affiche en direct
 * la quantite recue convertie en unites de stock (3 paquets de 100 -> « = 300 pièce(s) »).
 */
(function () {
    const form = document.getElementById('form-reception');
    if (!form) return;

    const format = new Intl.NumberFormat('fr-FR', {maximumFractionDigits: 3});

    function convertir(ligne) {
        if (ligne.dataset.conditionne !== 'true') return;
        const quantite = parseFloat(ligne.querySelector('.champ-recue').value) || 0;
        ligne.querySelector('.conversion-ligne').textContent =
            `= ${format.format(quantite * parseFloat(ligne.dataset.contenance))} ${ligne.dataset.uniteStock.toLowerCase()}(s)`;
    }

    form.querySelectorAll('tr.ligne').forEach((ligne) => {
        ligne.querySelector('.champ-recue').addEventListener('input', () => convertir(ligne));
        convertir(ligne);
    });
})();
