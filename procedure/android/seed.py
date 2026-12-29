"""Extract only product specifications for a private build. No photos or example dates."""
from pathlib import Path
import sys, zipfile, json, re
from xml.etree import ElementTree as ET

def catalog(path):
    groups = [dict(name=f'{n} 天组',days=n,cut=-1) for n in [30,35,40,45,60,90]]
    groups.append(dict(name="年 / 月标示 · 待核算",days=0,cut=-1))
    rows = {}
    with zipfile.ZipFile(path) as z:
        xml=lambda p:ET.fromstring(z.read(p))
        ss=[''.join(e.itertext()) for e in xml('xl/sharedStrings.xml')]
        for n in (1,2):
            for row in xml(f'xl/worksheets/sheet{n}.xml').findall('.//{*}row'):
                if int(row.get('r'))<3: continue
                values={}
                for c in row.findall('{*}c'):
                    v=c.findtext('{*}v') or ''
                    values[c.get('r')[0]]=ss[int(v)] if c.get('t')=='s' and v else v
                if not values.get('A'):continue
                name,spec,loc,example,period=[values[k].strip() for k in 'ABDEF']
                days=int(period[:-1]) if re.fullmatch(r'\d+天',period) else 0
                group=next(i for i,g in enumerate(groups) if g['days']==days)
                slot=(name,spec)
                item=dict(name=name,spec=spec,days=days,group=group,cut=-1,
                          period=period.replace('\n',' '),location=loc.split('打码')[0],
                          plain=bool(re.match(r'^\d{8}',example) and len(re.findall(r'\d{8}', example))==2))
                if slot in rows and item!=rows[slot]: raise ValueError(slot)
                rows[slot]=item
    return dict(schema=2,products=list(rows.values()),groups=groups,selected=-1,defaultCut=2,history=[])

if __name__=='__main__':
    data=catalog(sys.argv[1])
    target=Path(__file__).parent/'assets'/'catalog.json'
    target.parent.mkdir(exist_ok=True)
    target.write_text(json.dumps(data,ensure_ascii=False),encoding='utf8')
    print(len(data['products']),len(data['groups']))
