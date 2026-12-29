package cn.datecheck.app;

import android.icu.text.AlphabeticIndex;
import android.icu.text.Collator;
import java.util.*;

/** Compute a display order only. Stored product indices are also used by selection and group editing. */
final class ProductOrder {
    private static final AlphabeticIndex.ImmutableIndex<Object> INDEX =
        new AlphabeticIndex<Object>(Locale.SIMPLIFIED_CHINESE).addLabels(Locale.ENGLISH).buildImmutableIndex();

    static String initial(String name){
        String s=name.trim();
        if(s.isEmpty())return "#";
        String key=INDEX.getBucket(INDEX.getBucketIndex(s)).getLabel().toUpperCase(Locale.ROOT);
        return key.length()==1&&key.charAt(0)>='A'&&key.charAt(0)<='Z'?key:"#";
    }

    static List<Integer> sorted(Products p){
        List<Integer> indices=new ArrayList<>();
        String[] names=new String[p.size()],letters=new String[p.size()],specs=new String[p.size()];
        Collator zh=Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        for(int i=0;i<p.size();i++){
            Products.Entry e=p.at(i);
            indices.add(i);
            names[i]=e.row.optString("name").trim();
            letters[i]=initial(names[i]);
            if("#".equals(letters[i]))letters[i]="~";
            specs[i]=e.row.optString("spec");
        }
        indices.sort((a,b)->{
            int order=letters[a].compareTo(letters[b]);
            if(order==0)order=zh.compare(names[a],names[b]);
            if(order==0)order=zh.compare(specs[a],specs[b]);
            return order;
        });
        return indices;
    }
}
