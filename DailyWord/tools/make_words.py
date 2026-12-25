"""Rebuilds the word lists. Run from a folder holding enable1.txt and the unpacked SCOWL release in scowl/.

    python make_words.py path/to/res/raw
"""
import glob,re,random,sys
base=glob.glob('scowl/*/final')[0]
def lev(ns,*n):
    s=set()
    for pre in ns:
        for k in n:
            s|={w.strip() for w in open(f'{base}/{pre}-words.{k}',encoding='latin-1')}
    return {w for w in s if re.fullmatch('[a-z]{5}',w)}
en={w.strip() for w in open('enable1.txt')}
en5={w for w in en if len(w)==5 and w.isalpha()}
common=lev(['english','american'],10,20,35)
# everything any variant level up to 60 knows, plus ENABLE
allowed=en5|lev(['english','american','british'],10,20,35,40,50,55,60)
def inflected(w):
    if w.endswith('s') and not w.endswith(('ss','us','is')) and (w[:-1] in en or (w.endswith('es') and w[:-2] in en)): return True
    if w.endswith('ed') and (w[:-2] in en or w[:-1] in en): return True
    return False
ans=sorted(w for w in common&en5 if not inflected(w))
print(len(common),len(ans),len(allowed))
# Crude or hurtful words, and stiff comparatives nobody would guess.
skip=set('''abler barer bawdy bitch bluer booby bosom bossy busty butte cuter dimer direr enema fagot feces fiver freak freer gayer
goner harem homey horny icier lamer laxer liken liker lither liver manic merry moron muter nappy newer nicer nippy nuder obese odder
older oldie paler pansy penal penis perky pussy purer rarer rawer riper ruder safer saner semen shyer shied sissy slave slier sorer sperm
spook surer tamer truer urine uteri viler vomit weest whore wider wiser wryer pagan spank spunk erect groin breast tatty kinky crude
colon acing awing axing eking caper aping'''.split())-{'bossy','merry','liver','older','crude','caper','colon'}
hurtful=set('fagot fagin gipsy gypsy homos kikes lesbo lezzy negro nigra niger dagos dykes dykey darky coons chink gooks honky spics spick wetback whops yobbo pikey poofs poove poufs rapes raped raper hebes goyim abos jewed lezes'.split())
ans=[w for w in ans if w not in skip and w not in hurtful]
random.Random(2026).shuffle(ans)  # the daily order; changing it changes every phone's word
res='../../DailyWord/app/src/main/res/raw' if len(sys.argv)<2 else sys.argv[1]
open(res+'/answers.txt','w',newline='\n').write('\n'.join(ans)+'\n')
open(res+'/allowed.txt','w',newline='\n').write('\n'.join(sorted((allowed|set(ans))-hurtful))+'\n')
print(len(ans),'answers',len((allowed|set(ans))-hurtful),'allowed')
