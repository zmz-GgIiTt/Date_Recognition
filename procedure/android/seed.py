"""Extract only product specifications for a private build. No photos or example dates."""
from pathlib import Path
import sys, zipfile, json, re
from xml.etree import ElementTree as ET

def layout(example):
    text=re.sub(r'[ \t\r]+','',example.replace('：',':')).strip()
    text=re.sub(r'(\d{4})-(\d{2})-(\d{2})',r'\1\2\3',text)
    key=re.sub(r'\d{2}:\d{2}(?::\d{2})?', 'T',text)
    key=re.sub(r'\d{8}', 'D',key)
    return {"PD:D\nBB:D":"PD2","PD:D\nT\nBB:D":"PD3",
            "D\nD":"PLAIN2","D\nT\nD":"PLAIN3","P:D\nE:D":"PE",
            "DT\nD":"SIDE","DT":"STAMP","D\nT":"SPLIT","DRG":"RG","D":"DATE"}[key]

def catalog(path,visit=None):
    rows = {}
    with zipfile.ZipFile(path) as z:
        xml=lambda p:ET.fromstring(z.read(p))
        ss=[''.join(e.itertext()) for e in xml('xl/sharedStrings.xml')]
        styles=xml('xl/styles.xml')
        formats={k.get('numFmtId'):k.get('formatCode','').lower() for k in styles.findall('./{*}numFmts/{*}numFmt')}
        xfs=styles.find('{*}cellXfs')
        for n in (1,2):
            for row in xml(f'xl/worksheets/sheet{n}.xml').findall('.//{*}row'):
                if int(row.get('r'))<3: continue
                values={}
                for c in row.findall('{*}c'):
                    v=c.findtext('{*}v') or ''
                    # Numeric Excel date-time cells carry the layout in their display format.
                    if c.get('r').startswith('E') and c.get('t','n')=='n' and v:
                        num=xfs[int(c.get('s',0))].get('numFmtId')
                        fmt=formats.get(num,'mm-dd-yy' if num=='14' else '')
                        if 'yy' in fmt:
                            from datetime import datetime,timedelta
                            v=(datetime(1899,12,30)+timedelta(days=float(v))).strftime('%Y%m%d %H:%M:%S' if 'hh' in fmt else '%Y%m%d')
                    values[c.get('r')[0]]=ss[int(v)] if c.get('t')=='s' and v else v
                if not values.get('A'):continue
                name,spec,loc,example,period=[values[k].strip() for k in 'ABDEF']
                days=int(period[:-1]) if re.fullmatch(r'\d+天',period) else 0
                slot=(name,spec)
                item=dict(format=layout(example),name=name,spec=spec,days=days,group=-1,cut=-1,
                          period=period.replace('\n',' '),location=loc.split('打码')[0],
                          plain=bool(re.match(r'^\d{8}',example) and len(re.findall(r'\d{8}', example))==2))
                if visit:visit(n,row.get("r"),example,item["format"])
                if slot in rows and item!=rows[slot]: raise ValueError(slot)
                rows[slot]=item
    return dict(schema=5,products=list(rows.values()),groups=[],selected=-1,defaultCut=2,history=[])

if __name__=='__main__':
    data=catalog(sys.argv[1])
    target=Path(__file__).parent/'assets'/'catalog.json'
    target.parent.mkdir(exist_ok=True)
    target.write_text(json.dumps(data,ensure_ascii=False),encoding='utf8')
    print(len(data['products']),len(data['groups']))
