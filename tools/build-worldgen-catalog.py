"""Index native 26.3 starter definitions from the installed Minecraft resources."""
from pathlib import Path
import json, zipfile, hashlib, sys
ROOT = Path(__file__).resolve().parents[1]
jar = Path(sys.argv[1]) if len(sys.argv)>1 else Path.home() / '.gradle/caches/fabric-loom/26.3/minecraft-common.jar'
with zipfile.ZipFile(jar) as z:
    read = lambda name: json.loads(z.read(name))
    version = read('version.json')
    assert version['id'] == '26.3'
    catalog = {'minecraft_version': '26.3', 'data_pack_format': version['pack_version']['data_major'],
               'jar_sha256': hashlib.sha256(jar.read_bytes()).hexdigest(),
               'dimensions': read('data/minecraft/worldgen/world_preset/normal.json')['dimensions']}
    for kind in ('dimension_type', 'worldgen/noise_settings'):
        prefix = f'data/minecraft/{kind}/'
        catalog[kind] = {'minecraft:' + n[len(prefix):-5]: read(n) for n in z.namelist()
                         if n.startswith(prefix) and n.endswith('.json')}
    catalog['biomes'] = sorted('minecraft:' + n[len('data/minecraft/worldgen/biome/'):-5]
                               for n in z.namelist() if n.startswith('data/minecraft/worldgen/biome/') and n.endswith('.json'))
out = Path(sys.argv[2]) if len(sys.argv)>2 else ROOT / 'src/main/resources/assets/customdimensions/catalog/worldgen.json'
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(catalog, indent=2) + '\n', encoding='utf-8')
print('Catalog:', len(catalog['dimensions']), 'dimensions,', len(catalog['biomes']), 'biomes')
