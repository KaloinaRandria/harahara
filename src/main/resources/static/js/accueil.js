/*
 * Graphiques du tableau de bord (Chart.js), repris de Tantana.
 * Une seule echelle par graphique, legende HTML au-dessus, infobulle au survol, textes jamais dans la
 * couleur des series. Couleurs lues dans les variables --tt-* : les graphiques sont redessines quand
 * le theme change (evenement « tt:theme » de theme.js).
 */
(function () {
    const d = window.donneesAccueil;
    if (!d || typeof Chart === 'undefined') return;

    let graphiques = [];
    let modeCourbe = 'periode'; // conserve au changement de theme

    const montant = new Intl.NumberFormat('fr-FR', {minimumFractionDigits: 2, maximumFractionDigits: 2});
    const quantite = new Intl.NumberFormat('fr-FR', {maximumFractionDigits: 2});
    const nombre = (v) => Number(v) || 0;

    // Attendre la police Inter : sinon Chart.js mesure les libelles avec la police de secours
    (document.fonts ? document.fonts.ready : Promise.resolve()).then(dessiner);
    document.addEventListener('tt:theme', dessiner);

    function compact(v) {
        const a = Math.abs(v);
        if (a >= 1e9) return quantite.format(v / 1e9) + ' Md';
        if (a >= 1e6) return quantite.format(v / 1e6) + ' M';
        if (a >= 1e3) return quantite.format(v / 1e3) + ' k';
        return quantite.format(v);
    }

    /** Couleurs du theme affiche. L'infobulle inverse le fond et le texte. */
    function couleurs() {
        const s = getComputedStyle(document.documentElement);
        const v = (nom) => s.getPropertyValue(nom).trim();
        return {
            serie1: v('--tt-serie-1'), serie2: v('--tt-serie-2'), surface: v('--tt-surface'),
            grille: v('--tt-bordure'), axe: v('--tt-bordure-forte'),
            texte: v('--tt-texte'), texte2: v('--tt-texte-2'), muet: v('--tt-texte-3'), mono: v('--tt-mono')
        };
    }

    function dessiner() {
        graphiques.forEach((g) => g.destroy());
        graphiques = [];
        const c = couleurs();

        Chart.defaults.font.family = getComputedStyle(document.body).fontFamily;
        Chart.defaults.font.size = 12;
        Chart.defaults.color = c.muet;
        Chart.defaults.maintainAspectRatio = false;
        Chart.defaults.animation.duration = matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 400;
        Chart.defaults.plugins.legend.display = false;
        Object.assign(Chart.defaults.plugins.tooltip, {
            backgroundColor: c.texte, titleColor: c.surface, bodyColor: c.surface,
            padding: 10, cornerRadius: 8, boxPadding: 4, titleFont: {weight: '500'}
        });

        const axeValeurs = (format) => ({
            beginAtZero: true, border: {display: false}, grid: {color: c.grille, drawTicks: false},
            ticks: {padding: 8, maxTicksLimit: 6, font: {family: c.mono, size: 11}, callback: format}
        });
        const axeCategories = {
            grid: {display: false}, border: {color: c.axe},
            ticks: {padding: 6, maxRotation: 0, autoSkipPadding: 12, font: {family: c.mono, size: 11}}
        };
        const barre = {borderRadius: 4, borderSkipped: 'start', maxBarThickness: 22};
        const infobulle = (format, suffixe) => ({callbacks: {
            label: (ctx) => ` ${ctx.dataset.label} : ${format.format(ctx.chart.options.indexAxis === 'y' ? ctx.parsed.x : ctx.parsed.y)}${suffixe}`
        }});
        const ajouter = (id, configuration) => {
            const toile = document.getElementById(id);
            if (!toile) return null;
            const graphique = new Chart(toile, configuration);
            graphiques.push(graphique);
            return graphique;
        };

        if (d.courbe) dessinerCourbe(c, axeValeurs, axeCategories, infobulle, ajouter);

        if (d.ventes) {
            ajouter('graphique-mensuel', {
                type: 'bar',
                data: {labels: d.ventes.mois, datasets: [
                    {label: "Chiffre d'affaires net", data: d.ventes.ca.map(nombre), backgroundColor: c.serie1, ...barre},
                    {label: 'Marge nette', data: d.ventes.marge.map(nombre), backgroundColor: c.serie2, ...barre}
                ]},
                options: {
                    datasets: {bar: {categoryPercentage: 0.62, barPercentage: 0.92}},
                    interaction: {mode: 'index', intersect: false},
                    plugins: {tooltip: infobulle(montant, ' MGA')},
                    scales: {x: axeCategories, y: axeValeurs(compact)}
                }
            });
        }

        if (d.encaissements) {
            ajouter('graphique-encaissements', {
                type: 'bar',
                data: {labels: d.encaissements.modes, datasets: [
                    {label: 'Encaissé net', data: d.encaissements.montants.map(nombre), backgroundColor: c.serie1, ...barre}
                ]},
                options: {
                    indexAxis: 'y',
                    interaction: {mode: 'index', axis: 'y', intersect: false},
                    plugins: {tooltip: infobulle(montant, ' MGA')},
                    scales: {
                        x: {...axeValeurs(compact), ticks: {...axeValeurs(compact).ticks, maxTicksLimit: 4}},
                        y: {grid: {display: false}, border: {color: c.axe}, ticks: {color: c.texte2, padding: 6}}
                    }
                }
            });
        }

        if (d.production) {
            // pile : liseré de la couleur du fond entre les deux segments, arrondi en haut seulement
            const ratees = d.production.ratees.map(nombre);
            ajouter('graphique-production', {
                type: 'bar',
                data: {labels: d.production.mois, datasets: [
                    {label: 'Bonnes', data: d.production.bonnes.map(nombre), backgroundColor: c.serie1, maxBarThickness: 22,
                        borderSkipped: 'start', borderRadius: (ctx) => ratees[ctx.dataIndex] > 0 ? 0 : 4},
                    {label: 'Ratées', data: ratees, backgroundColor: c.serie2, maxBarThickness: 22,
                        borderRadius: {topLeft: 4, topRight: 4}, borderSkipped: false,
                        borderColor: c.surface, borderWidth: {bottom: 2}}
                ]},
                options: {
                    interaction: {mode: 'index', intersect: false},
                    plugins: {tooltip: infobulle(quantite, ' pièce(s)')},
                    scales: {x: {...axeCategories, stacked: true}, y: {...axeValeurs(compact), stacked: true}}
                }
            });
        }
    }

    /** CA de la periode et de la periode precedente, par rang ou cumule. */
    function dessinerCourbe(c, axeValeurs, axeCategories, infobulle, ajouter) {
        // null = rang sans equivalent dans la periode precedente (plus courte) : pas de trait
        const valeurs = (serie) => serie.map((v) => (v === null ? null : nombre(v)));
        const cumul = (serie) => {
            let total = 0;
            return valeurs(serie).map((v) => (v === null ? null : (total += v)));
        };
        const series = {
            periode: [valeurs(d.courbe.ca), valeurs(d.courbe.caPrecedent)],
            cumul: [cumul(d.courbe.ca), cumul(d.courbe.caPrecedent)]
        };
        const graphique = ajouter('graphique-courbe-ca', {
            type: 'line',
            data: {labels: d.courbe.libelles, datasets: [
                {label: d.courbe.periode, data: series[modeCourbe][0], borderColor: c.serie1, borderWidth: 2,
                    backgroundColor: c.serie1, cubicInterpolationMode: 'monotone',
                    pointRadius: d.courbe.ca.length <= 31 ? 4 : 0, pointHoverRadius: 5,
                    pointBorderColor: c.surface, pointBorderWidth: 2},
                {label: d.courbe.periodePrecedente, data: series[modeCourbe][1], borderColor: c.muet, borderWidth: 2,
                    backgroundColor: c.muet, borderDash: [5, 4], cubicInterpolationMode: 'monotone',
                    pointRadius: 0, pointHoverRadius: 4}
            ]},
            options: {
                interaction: {mode: 'index', intersect: false},
                plugins: {tooltip: {filter: (item) => item.parsed.y !== null, ...infobulle(montant, ' MGA')}},
                scales: {x: axeCategories, y: axeValeurs(compact)}
            }
        });
        const boutons = document.querySelectorAll('[data-mode-courbe]');
        // onclick : remplace le gestionnaire du graphique precedent apres un changement de theme
        boutons.forEach((bouton) => {
            bouton.onclick = () => {
                modeCourbe = bouton.dataset.modeCourbe;
                boutons.forEach((b) => {
                    b.classList.toggle('active', b === bouton);
                    b.setAttribute('aria-pressed', String(b === bouton));
                });
                graphique.data.datasets.forEach((serie, i) => { serie.data = series[modeCourbe][i]; });
                graphique.update();
            };
        });
    }
})();
