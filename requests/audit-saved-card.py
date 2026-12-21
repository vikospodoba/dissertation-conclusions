"""Check saved card evidence against unchanged page text and local originals; no network."""
import argparse
import hashlib
import json
from collections import Counter
from pathlib import Path
from pypdf import PdfReader


def evidence_nodes(node, address):
    if isinstance(node, dict):
        if {'quote', 'page', 'start', 'end', 'method'} <= node.keys():
            yield address, node
        for key, value in node.items():
            yield from evidence_nodes(value, f'{address}.{key}')
    elif isinstance(node, list):
        for index, value in enumerate(node):
            yield from evidence_nodes(value, f'{address}[{index}]')


def audit(snapshot, originals):
    files = {}
    for path in originals.rglob('*.pdf'):
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        files.setdefault(digest, path)
    results, errors, count = [], [], 0
    card = snapshot['card']
    for doc in card['documents']:
        pages = {p['number']: p for p in doc['pages']}
        original = files.get(doc['sha256'])
        physical_pages = len(PdfReader(str(original)).pages) if original else None
        if not original:
            errors.append(f"{doc['id']}: original SHA-256 not found")
        addressed = 0
        for address, item in evidence_nodes(doc, doc['id']):
            addressed += 1
            count += 1
            page = pages.get(item['page'])
            if not page:
                errors.append(f'{address}: page missing')
                continue
            # Java offsets count UTF-16 code units, not Python code points.
            raw = page['text'].encode('utf-16-le')
            start, end = item['start'], item['end']
            valid = 0 <= start <= end <= len(raw) // 2
            actual = raw[start * 2:end * 2].decode('utf-16-le') if valid else None
            if actual != item['quote']:
                errors.append(f'{address}: exact quote/offset mismatch')
            if item['method'] != page['method']:
                errors.append(f'{address}: recognition method mismatch')
            if physical_pages is not None and not 1 <= item['page'] <= physical_pages:
                errors.append(f'{address}: page outside original PDF')
        missing = [key for key, field in doc['fields'].items() if not field['values']]
        results.append(dict(id=doc['id'], filename=doc['filename'], kind=doc['kind'], status=doc['status'],
                            sha256=doc['sha256'], original=str(original) if original else None,
                            originalPages=physical_pages, readPages=len(pages), evidenceCount=addressed,
                            participants=len(doc['participants']), remarks=len(doc['remarks']), missingFields=missing,
                            reasons=doc['reasons']))
    return dict(snapshot=snapshot['id'], defense=snapshot['defenseId'], version=snapshot['version'],
                documents=len(results), uniqueOriginals=len({r['sha256'] for r in results}),
                evidenceCount=count, remarks=sum(r['remarks'] for r in results),
                participants=sum(r['participants'] for r in results),
                readStatuses=dict(Counter(r['status'] for r in results)), conflicts=card['conflicts'],
                errors=errors, documentResults=results,
                limitation='Checks provenance and physical page addresses; does not prove OCR accuracy or scientific correctness.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('snapshot', type=Path)
    parser.add_argument('originals', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    report = audit(json.loads(args.snapshot.read_text(encoding='utf-8-sig')), args.originals)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps({key: value for key, value in report.items() if key not in ('documentResults', 'conflicts')}, ensure_ascii=True))
    raise SystemExit(1 if report['errors'] else 0)
