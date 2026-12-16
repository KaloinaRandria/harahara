/*
 * Saisie d'un transfert (tr-saisie) : changer l'entrepot de depart recharge la page avec son stock,
 * bouton « Tout » par article, filtre, nombre d'articles deplaces et quantites superieures au disponible.
 */
(function () {
    const form = document.getElementById('form-transfert');
    if (!form) return;

    const source = form.querySelector('#sourceId');
    const destination = form.querySelector('#destinationId');
    const champs = [...form.querySelectorAll('.champ-quantite')];
    const nombre = (v) => { const n = parseFloat(v); return isNaN(n) ? 0 : n; };

    source.addEventListener('change', () => {
        const params = new URLSearchParams({source: source.value});
        if (destination.value && destination.value !== source.value) params.set('destination', destination.value);
        window.location.href = form.dataset.url + '?' + params;
    });

    function recalculer() {
        champs.forEach((c) => {
            const trop = nombre(c.value) > nombre(c.dataset.disponible);
            c.classList.toggle('is-invalid', trop);
            c.title = trop ? 'Plus que le stock disponible' : '';
        });
        document.getElementById('nb-articles').textContent = champs.filter((c) => nombre(c.value) > 0).length;
    }

    form.addEventListener('input', recalculer);
    form.addEventListener('click', (e) => {
        const bouton = e.target.closest('.tout');
        if (!bouton) return;
        const champ = bouton.closest('td').querySelector('.champ-quantite');
        champ.value = champ.dataset.disponible;
        recalculer();
    });

    const filtre = document.getElementById('filtre-articles');
    filtre.addEventListener('input', () => {
        const t = filtre.value.trim().toLowerCase();
        form.querySelectorAll('#table-articles tr.ligne').forEach((tr) => { tr.hidden = t !== '' && !tr.dataset.texte.includes(t); });
    });
    // Entree dans le filtre ne doit pas envoyer le formulaire
    filtre.addEventListener('keydown', (e) => { if (e.key === 'Enter') e.preventDefault(); });
    recalculer();
})();
