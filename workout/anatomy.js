/* Stylised human anatomy: front + back, one shape per muscle group.
   Muscle ids match free-exercise-db tags (spaces → underscore). Left side is drawn,
   right side is mirrored around x = 100. */
const ANATOMY = (() => {
  const M = (id, d, mirror = true) => ({ id, d, mirror });

  const SIL = // left half silhouette (mirrored)
    'M100,58 L90,58 Q86,62 84,64 Q70,66 60,72 Q46,78 45,96 Q43,112 45,130 Q41,158 38,182 Q34,200 32,214 ' +
    'Q29,226 34,229 Q41,230 43,216 Q49,198 53,184 Q60,162 62,140 L65,124 Q66,160 69,190 ' +
    'Q61,214 61,252 Q61,290 67,314 Q61,350 65,392 Q60,410 68,416 L83,416 Q86,404 83,392 ' +
    'Q89,352 85,316 Q93,290 96,258 L100,232 Z';

  const front = [
    M('neck',        'M91,54 L97,54 L99,70 L94,70 Q90,62 91,54 Z'),
    M('traps',       'M89,62 Q78,68 64,74 Q76,74 90,71 Z'),
    M('shoulders',   'M64,75 Q50,78 48,94 Q47,106 51,114 L58,108 Q62,92 72,80 Z'),
    M('chest',       'M99,78 L74,80 Q63,90 64,106 Q76,118 99,114 Z'),
    M('biceps',      'M51,117 Q45,132 47,150 L57,153 Q64,136 62,114 L58,111 Z'),
    M('forearms',    'M46,156 Q40,180 37,205 L45,208 Q55,186 58,158 Z'),
    M('abdominals',  'M88,119 L98,119 L98,132 L88,133 Z M88,137 L98,136 L98,150 L88,150 Z M88,154 L98,154 L98,168 L88,168 Z M89,172 L98,172 L98,196 Q92,192 89,182 Z'),
    M('abdominals',  'M85,120 L69,114 Q66,150 73,186 L86,192 Q83,160 85,120 Z'),
    M('abductors',   'M73,196 Q64,204 63,224 L69,230 Q72,212 82,204 Z'),
    M('adductors',   'M99,214 L86,208 Q86,238 94,264 L99,252 Z'),
    M('quadriceps',  'M83,206 Q68,214 66,250 Q65,282 72,302 L85,304 Q94,276 95,258 Q88,236 83,206 Z'),
    M('calves',      'M70,322 Q63,352 69,390 L78,390 Q84,352 82,322 Z'),
  ];

  const back = [
    M('neck',        'M93,52 L107,52 L108,64 L92,64 Z', false),
    M('traps',       'M100,60 L90,62 Q78,68 65,75 L80,84 Q93,96 100,124 Z'),
    M('shoulders',   'M64,76 Q50,78 48,94 Q47,106 51,114 L58,108 Q62,92 78,86 Z'),
    M('middle_back', 'M79,88 Q92,99 97,118 L99,124 L99,134 L88,126 Q76,116 71,98 Z'),
    M('lats',        'M70,102 Q66,124 70,150 Q78,170 93,180 L97,160 L95,138 L87,128 Q75,118 70,102 Z'),
    M('lower_back',  'M93,140 L99,136 L99,198 L89,198 Q86,170 93,140 Z'),
    M('triceps',     'M51,117 Q44,132 47,150 L57,153 Q63,134 62,112 L58,111 Z'),
    M('forearms',    'M46,156 Q40,180 37,205 L45,208 Q55,186 58,158 Z'),
    M('abductors',   'M84,194 Q70,194 65,208 L70,214 Q74,202 86,200 Z'),
    M('glutes',      'M99,202 L84,200 Q68,206 67,226 Q70,246 86,248 Q98,246 99,234 Z'),
    M('hamstrings',  'M70,252 Q66,282 72,306 L85,306 Q94,278 95,252 Q86,258 70,252 Z'),
    M('adductors',   'M97,252 L94,284 L99,272 Z'),
    M('calves',      'M68,320 Q60,342 66,368 Q72,380 78,368 Q87,344 84,320 Z'),
  ];

  const NAMES = {
    neck:'Neck', traps:'Traps', shoulders:'Shoulders', chest:'Chest', biceps:'Biceps', triceps:'Triceps',
    forearms:'Forearms', abdominals:'Abs & Obliques', lats:'Lats', middle_back:'Middle back',
    lower_back:'Lower back', glutes:'Glutes', abductors:'Abductors', adductors:'Adductors',
    quadriceps:'Quadriceps', hamstrings:'Hamstrings', calves:'Calves',
  };
  const ALL = Object.keys(NAMES);

  function shapes(list) {
    return list.map(m => {
      const p = `<path class="mus" data-m="${m.id}" d="${m.d}"/>`;
      return m.mirror ? p + `<path class="mus" data-m="${m.id}" d="${m.d}" transform="translate(200,0) scale(-1,1)"/>` : p;
    }).join('');
  }
  function figure(list, label) {
    return `<g>
      <ellipse class="sil" cx="100" cy="32" rx="16" ry="21"/>
      <path class="sil" d="${SIL}"/><path class="sil" d="${SIL}" transform="translate(200,0) scale(-1,1)"/>
      ${shapes(list)}
      <text class="lbl" x="100" y="436" text-anchor="middle">${label}</text></g>`;
  }
  /* svg(): full front+back map. Pass {mini:true} for thumbnail use. */
  function svg(opts = {}) {
    const cls = opts.mini ? 'body-svg mini' : 'body-svg';
    return `<svg class="${cls}" viewBox="0 0 400 444" xmlns="http://www.w3.org/2000/svg">
      ${figure(front, opts.mini ? '' : 'FRONT')}
      <g transform="translate(200,0)">${figure(back, opts.mini ? '' : 'BACK')}</g></svg>`;
  }
  const key = s => String(s || '').replace(/ /g, '_');
  return { svg, NAMES, ALL, key };
})();
