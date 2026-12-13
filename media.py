"""Build a trusted Sounds catalog from operator-supplied RSS files or trim local audio."""
import argparse
import pathlib
import subprocess
import re
import urllib.parse
import xml.etree.ElementTree as ET

def rss(file, prefix, hosts):
    data = file.read_bytes()
    if len(data)>5_000_000 or b'<!DOCTYPE' in data.upper() or not re.fullmatch('[a-z0-9_-]{1,50}',prefix):
        raise ValueError('Use a short slug and a small RSS feed without DTDs')
    for index, item in enumerate(ET.fromstring(data).iterfind('./channel/item'),1):
        link = item.find('enclosure')
        if link is None or not link.get('type','audio/').startswith('audio/'):
            continue
        url = link.get('url','')
        u = urllib.parse.urlsplit(url)
        if u.scheme=='https' and u.hostname in hosts and u.username is None and u.port in (None,443) and not re.search(r'[\s\\]',url):
            print(f'{prefix}-{index}\t{url}')

def main():
    parser=argparse.ArgumentParser()
    sub=parser.add_subparsers(dest='action',required=True)
    feed=sub.add_parser('rss')
    feed.add_argument('file',type=pathlib.Path)
    feed.add_argument('slug')
    feed.add_argument('hosts',nargs='+')
    trim=sub.add_parser('trim')
    trim.add_argument('file',type=pathlib.Path)
    trim.add_argument('output',type=pathlib.Path)
    args=parser.parse_args()
    if args.action=='rss':
        rss(args.file,args.slug,args.hosts)
    else:
        if not args.file.is_file() or args.output.suffix.lower()!='.flac':
            parser.error('Provide a local audio file and a new .flac output')
        edge='silenceremove=start_periods=1:start_duration=0.04:start_threshold=-55dB:start_silence=0.08'
        subprocess.run(['ffmpeg','-v','error','-n','-protocol_whitelist','file','-i',str(args.file.resolve()),
                        '-vn','-af',edge+',areverse,'+edge+',areverse','-c:a','flac',str(args.output.resolve())],check=True)

if __name__=='__main__':
    main()
