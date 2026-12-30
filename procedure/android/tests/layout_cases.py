"""Generate private OCR test input from BOTH sheets. Never package this in release assets."""
import sys, re
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from seed import catalog
def save(sheet,row,example,fmt):
    lines=[line.strip() for line in example.replace('：',':').splitlines()]
    dates=re.findall(r'\d{8}',example)
    time=re.search(r'\d\d:\d\d(?::\d\d)?',' '.join(lines))
    cases.append('\t'.join([f'{sheet}-{row}',fmt,dates[0],time[0] if time else '-',
                            dates[1] if len(dates)>1 else '-', '|'.join(lines)]))
cases=[]
catalog(sys.argv[1],save)
Path('.build/layout032.tsv').write_text('\n'.join(cases),encoding='utf8')
print(len(cases),'workbook rows')
