#!/usr/bin/env python3
"""Backfill step photos for recipes that were imported before step-image support.

Dry-run by default. Uses the already-uploaded image cache when possible, otherwise uploads
the local source image through the normal authenticated upload API. Only recipes whose
creator is the logged-in catalog administrator are changed.
"""
import argparse
import getpass
import hashlib
import json
import os
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

from catalog_images import prepare_image
from collect_open_sources import OUT, write_json
from import_catalog import api_json


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--url', default='https://api.familyrecipes.live')
    parser.add_argument('--input', type=Path,
                        default=OUT / 'normalized' / 'recipes.jsonl')
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--limit', type=int, default=0)
    parser.add_argument('--login-email', help='Catalog administrator email; password is prompted')
    args = parser.parse_args()

    rows = [json.loads(line) for line in args.input.read_text().splitlines() if line.strip()]
    rows = [row for row in rows if any(step.get('image') for step in row.get('steps', []))]
    if args.limit:
        rows = rows[:args.limit]
    print(f'{len(rows)} recipes with mapped step photos; apply={args.apply}')

    url = args.url.rstrip('/')
    parsed = urllib.parse.urlparse(url)
    if parsed.scheme != 'https' and not (parsed.scheme == 'http' and parsed.hostname in ('127.0.0.1', 'localhost')):
        raise SystemExit('Use HTTPS or localhost')

    token = os.environ.get('CATALOG_ADMIN_TOKEN')
    if args.login_email:
        print(f'登录服务器：{url}；账号邮箱：{args.login_email.strip()}')
        login = urllib.request.Request(
            url + '/api/auth/login',
            data=json.dumps(dict(email=args.login_email.strip(),
                                 password=getpass.getpass('App 注册账号密码（不是 SSH/MySQL 密码，输入不显示）: '))).encode(),
            headers={'Content-Type': 'application/json'})
        session = api_json(login, 30, login=True)
        if session.get('code') != 200:
            raise SystemExit('Administrator login failed')
        token = session['data']['token']
    if not token:
        token = getpass.getpass('Data administrator login token (hidden): ')

    def request(path, body=None, content_type='application/json', method=None):
        payload = body if isinstance(body, bytes) else json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(
            url + path, data=payload, method=method,
            headers={'Authorization': 'Bearer ' + token,
                     'Content-Type': content_type,
                     'X-Content-Original': 'true'})
        data = api_json(req, 120)
        if data.get('code') != 200:
            raise RuntimeError(data.get('message', 'API failure'))
        return data.get('data')

    imported = {item['source_identity']: item['recipe_id'] for item in request('/api/catalog/imported')}
    owner = request('/api/auth/me')['id']
    cache_file = OUT / 'normalized' / ('uploads-' + hashlib.sha256((url + ':' + str(owner)).encode()).hexdigest()[:12] + '.json')
    cache = json.loads(cache_file.read_text()) if cache_file.exists() else {}

    def upload(ref):
        if not ref.startswith('local:'):
            return ref
        file = (OUT / ref[6:]).resolve()
        if not file.is_relative_to(OUT.resolve()) or not file.is_file():
            raise ValueError('Invalid local image path')
        digest = hashlib.sha256(file.read_bytes()).hexdigest()
        if digest in cache:
            return cache[digest]
        if not args.apply:
            return None
        prepared, mime = prepare_image(file, OUT / 'normalized' / 'upload-images')
        extension = '.png' if mime == 'image/png' else '.jpg'
        boundary = uuid.uuid4().hex
        content = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="image{extension}"'
                   f'\r\nContent-Type: {mime}\r\n\r\n').encode() + prepared.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
        result = request('/api/upload/image', content, 'multipart/form-data; boundary=' + boundary)
        cache[digest] = result
        write_json(cache_file, cache)
        return result

    stats = {'candidates': 0, 'not_imported': 0, 'already_ok': 0, 'updated': 0,
             'missing_cache': 0, 'other_creator': 0, 'failed': 0}
    for index, row in enumerate(rows, 1):
        provenance = row['provenance']
        identity = hashlib.sha256((provenance['source'] + '\n' + provenance['source_id']).encode()).hexdigest()
        recipe_id = imported.get(identity)
        name = row['recipe']['name']
        if not recipe_id:
            stats['not_imported'] += 1
            continue
        stats['candidates'] += 1
        try:
            detail = request(f'/api/recipes/{recipe_id}')
            if detail.get('creator_id') not in (None, owner):
                stats['other_creator'] += 1
                print(f'{index}/{len(rows)} skip {name}: creator {detail.get("creator_id")} != {owner}', flush=True)
                continue
            steps_by_number = {step['step_number']: step for step in detail.get('steps', [])}
            changed = False
            step_urls = set()
            for step in row.get('steps', []):
                if not step.get('image'):
                    continue
                target = steps_by_number.get(step['step_number'])
                if not target:
                    continue
                remote = upload(step['image'])
                if remote is None:
                    stats['missing_cache'] += 1
                    continue
                step_urls.add(remote)
                if target.get('image') != remote:
                    target['image'] = remote
                    changed = True
            if not changed:
                stats['already_ok'] += 1
                continue
            if not args.apply:
                print(f'{index}/{len(rows)} would update {name} ({recipe_id})', flush=True)
                stats['updated'] += 1
                continue
            covered = {step.get('image') for step in detail.get('steps', []) if step.get('image')}
            detail['images'] = [
                image for image in detail.get('images', [])
                if image.get('url') == detail.get('cover_image') or image.get('url') not in covered
            ]
            recipe = {key: detail.get(key) for key in (
                'id', 'name', 'description', 'cover_image', 'cooking_time', 'difficulty',
                'servings', 'visibility', 'kitchen_id', 'shared_group_ids', 'owner_group_id', 'images')}
            body = {
                'recipe': recipe,
                'tags': detail.get('tags', []),
                'ingredients': detail.get('ingredients', []),
                'steps': detail.get('steps', []),
                'cookUserIds': [cook.get('id') for cook in detail.get('cooks', []) if cook.get('id')],
                'externalRecipes': detail.get('external_recipes', []),
            }
            request(f'/api/recipes/{recipe_id}', body, method='PUT')
            stats['updated'] += 1
            print(f'{index}/{len(rows)} updated {name} ({recipe_id})', flush=True)
        except (SystemExit, Exception) as error:
            stats['failed'] += 1
            print(f'{index}/{len(rows)} failed {name} ({recipe_id}): {error}', flush=True)
    print(json.dumps(stats, ensure_ascii=False))
    if stats['failed']:
        raise SystemExit(1)


if __name__ == '__main__':
    main()
