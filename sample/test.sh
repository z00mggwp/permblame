#!/bin/bash
# Uses the plugin in a real app. Arguments: a Gradle command, and what else to give to it.
set -e
cd "$(dirname "$0")"
rm -f app/permissions.txt
G=("$@")
run() { "${G[@]}" --console=plain -q "$@"; }
say() { sed 's/^/RESULT /' "$1"; }
need() { grep -qF -- "$2" "$1" || { echo "RESULT missing: $2"; exit 1; }; }
must_fail() { if run "$@" > err.txt 2>&1; then echo "RESULT did not fail: $*"; exit 1; fi; }

run permissions > out.txt || { tail -40 out.txt; exit 1; }
say out.txt
need out.txt "      your module :sdk"
need out.txt "androidx.work:work-runtime:2.9.0"
need out.txt "com.google.android.gms.permission.AD_ID"
need out.txt "through com.google.android.gms:play-services-ads:23.0.0"
if grep -q READ_CONTACTS out.txt; then echo "RESULT shows a permission that was removed"; exit 1; fi

# The finished manifest is the judge: the list has to be exactly the same
M=$(find app/build/intermediates -name AndroidManifest.xml -path '*/merged_manifest/*elease*' | head -1)
python3 - "$M" > real.txt <<'P'
import sys, xml.etree.ElementTree as E
a = '{http://schemas.android.com/apk/res/android}name'
print('\n'.join(sorted(e.get(a).replace('android.permission.', '', 1) for e in E.parse(sys.argv[1]).getroot() if e.tag.startswith('uses-permission'))))
P
awk '/^Hardware|^\(!\)/ {exit} /^  [^ ]/ {sub(",.*", "", $1); print $1}' out.txt | sort > said.txt
LC_ALL=C sort -o real.txt real.txt; LC_ALL=C sort -o said.txt said.txt
diff real.txt said.txt && echo "RESULT $(wc -l < real.txt) permissions, the same as in the finished app"

# The same list as JSON
run permissions -Ppermblame.json=build/out/report.json > json.txt
need json.txt "Wrote JSON report to"
python3 - app/build/out/report.json > json-said.txt <<'P'
import sys, json
r = json.load(open(sys.argv[1]))
assert r['variant'] == 'release'
assert any(l.get('through', '').startswith('com.google.android.gms:play-services-ads') for e in r['entries'] for l in e['libraries'])
print('\n'.join(sorted(e['name'].replace('android.permission.', '', 1) for e in r['entries'] if e['kind'].startswith('permission'))))
P
LC_ALL=C sort -o json-said.txt json-said.txt
diff real.txt json-said.txt && echo "RESULT the JSON has the same"

must_fail checkPermissions; need err.txt "There is no permissions.txt yet"
run savePermissions
run checkPermissions
must_fail checkPermissions -Pcamera; sed -n '/does not ask/,/If that/p' err.txt | sed 's/^/RESULT /'
need err.txt "new   permission android.permission.CAMERA   (!)"
need err.txt "from com.journeyapps:zxing-android-embedded:4.3.0"
echo "RESULT everything works"
