"""Identity, language coverage and test/client separation checks; Python stdlib only."""
import json
import hashlib
from pathlib import Path
import re
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def unique(pairs):
    result = {}
    for key, value in pairs:
        assert key not in result, f"Duplicate JSON key: {key}"
        result[key] = value
    return result


def parse(text):
    return json.loads(text, object_pairs_hook=unique)


props = dict(line.split('=', 1) for line in (ROOT / 'gradle.properties').read_text().splitlines() if '=' in line)
languages = {locale: parse((ROOT / f'src/main/resources/assets/customdimensions/lang/{locale}.json').read_text(encoding='utf-8'))
             for locale in ('en_us', 'en_gb', 'fr_fr', 'es_es')}
baseline = languages['en_us']
used = set()
for path in (ROOT / 'src/client/java').rglob('*.java'):
    used.update(re.findall(r'"(customdimensions\.[a-z_.]+)"', path.read_text(encoding='utf-8')))
used = {key for key in used if not key.endswith('.')}
for family, values in {'work': ('search','all','new','replace','edit','remove','undo','add','name','generator','state','empty','draft','stored','unverified','explain'),'home.biomes': ('available', 'incompatible', 'optional'), 'editor.tab': ('general','biomes','source'), 'editor.error': ('identity','replacement','template','source','sea_level'), 'climate': ('temperature','humidity','continentalness','erosion','depth','weirdness')}.items():
    used.update(f'customdimensions.{family}.{value}' for value in values)
assert used <= baseline.keys(), f'Missing keys: {used - baseline.keys()}'
for locale, language in languages.items():
    assert language.keys() == baseline.keys(), f'Different keys: {locale}'
    for key, value in language.items():
        assert key.startswith('customdimensions.') and isinstance(value, str) and value.strip(), key
        assert re.findall(r'%(?:\d+\$)?[sd]', value) == re.findall(r'%(?:\d+\$)?[sd]', baseline[key]), key
print(f'PASS translations: {len(baseline)} keys x {len(languages)} languages')

with zipfile.ZipFile(ROOT / f'build/libs/customdimensions-{props["mod_version"]}.jar') as jar:
    names = jar.namelist()
    assert 'fr/zazac1/customdimensions/client/tutorial/TutorialSession.class' in names
    assert 'fr/zazac1/customdimensions/client/tutorial/TutorialOverlay.class' in names
    for service in ('DimensionLibrary', 'DimensionTransition', 'GenerationSettings',
                    'DimensionValidation', 'BiomeExportIndex', 'StrictJson'):
        assert f'fr/zazac1/customdimensions/{service}.class' in names, service
    assert not any('DimensionTutorial' in n or 'TutorialApiChecks' in n for n in names)
    metadata = parse(jar.read('fabric.mod.json'))
    assert metadata['id'] == props['mod_id'] == 'customdimensions'
    assert metadata['name'] == 'Custom Dimensions' and metadata['version'] == props['mod_version']
    assert metadata['depends']['minecraft'] == props['minecraft_version'] == '26.3'
    assert metadata['depends']['java'] == '>=25'
    assert metadata['depends']['fabricloader'] == '>=' + props['loader_version']
    assert not {'modmenu', 'custombiomes', 'customrecipe', 'customloottables'} & metadata['depends'].keys()
    assert 'modmenu' in metadata['suggests']
    assert metadata['icon'] in names and 'LICENSE_customdimensions' in names
    assert metadata['icon'] == 'assets/customdimensions/icon.png'
    manifest = ROOT / 'docs/branding-manifest.json'
    if not manifest.exists():
        manifest = ROOT / 'docs/media/manifest.json'
    branding = parse(manifest.read_text(encoding='utf-8'))
    for path, digest in branding['runtime'].items():
        resource = path.removeprefix('src/main/resources/')
        data = jar.read(resource)
        assert data[:8] == b'\x89PNG\r\n\x1a\n', resource
        assert struct.unpack('>II', data[16:24]) == (512, 512), resource
        assert data[24:26] == bytes([8, 6]), f'Expected RGBA8: {resource}'
        assert hashlib.sha256(data).hexdigest() == digest, f'Wrong branding resource: {resource}'
    assert jar.read('assets/customdimensions/icon.png') == jar.read('assets/customdimensions/textures/gui/pause_button.png')
    assert 'assets/customdimensions/textures/gui/globe.png' in names
    for kind in ('master_logo', 'master_banner'):
        assert hashlib.sha256((ROOT / branding[kind]['path']).read_bytes()).hexdigest() == branding[kind]['sha256'], kind
    for entries in metadata['entrypoints'].values():
        for cls in entries:
            assert cls.startswith('fr.zazac1.customdimensions.') and cls.replace('.', '/') + '.class' in names, cls
    assert metadata['mixins'] == [{'config': 'customdimensions.client.mixins.json', 'environment': 'client'}]
    mixin = parse(jar.read('customdimensions.client.mixins.json'))
    assert mixin['compatibilityLevel'] == 'JAVA_25' and not mixin.get('mixins')
    for cls in mixin['client']:
        assert (mixin['package'] + '.' + cls).replace('.', '/') + '.class' in names
    for name in names:
        assert '/smoke/' not in name and 'FoundationSmoke' not in name and 'EditorSmokeChecks' not in name and not name.startswith('data/'), name
        assert not name.startswith('META-INF/jars/'), name
        assert 'WeightedBiomeSource' not in name, name
        assert 'custombiomes/' not in name and 'CustomBiomesMod' not in name, name
        if name.endswith('.class'):
            assert struct.unpack('>H', jar.read(name)[6:8])[0] == 69, name
            if name.startswith('fr/zazac1/customdimensions/') and '/client/' not in name:
                data = jar.read(name)
                assert b'net/minecraft/client/' not in data, name
                assert b'fr/zazac1/custombiomes/' not in data and b'fr.zazac1.custombiomes.' not in data, name
    for locale, language in languages.items():
        assert parse(jar.read(f'assets/customdimensions/lang/{locale}.json')) == language
with zipfile.ZipFile(ROOT / f'build/libs/customdimensions-{props["mod_version"]}-sources.jar') as jar:
    assert not any('DimensionTutorial' in n or 'TutorialApiChecks' in n for n in jar.namelist())
    assert all('/smoke/' not in name and 'FoundationSmoke' not in name and 'EditorSmokeChecks' not in name for name in jar.namelist())
    for directory in (ROOT / 'src/main/java', ROOT / 'src/client/java'):
        for path in directory.rglob('*.java'):
            assert jar.read(path.relative_to(directory).as_posix()) == path.read_bytes(), path
for path in (ROOT / 'src/main/java').rglob('*.java'):
    assert 'net.minecraft.client' not in path.read_text(encoding='utf-8'), f'Client import in common code: {path}'
print('PASS JAR identity, Java 25, entrypoints, resources, client-only mixins and optional integrations')
print('PASS production/source JAR test exclusion and common/client separation')
print('PASS common services, source parity and no direct linkage to Biomes in common bytecode')
print('PASS approved logo: metadata path, 512x512 RGBA resources in JAR, separate globe and unchanged 4K masters')
