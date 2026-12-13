package com.slashpromo.app;

import java.io.*;
import java.util.*;

/** Bilingual lessons are self-contained so the daily word and games also work before a download. */
final class WordPractice {
    static final String[] MODES={"Meaning match","Urdu match","Missing word","Synonyms","Antonyms","Spelling"};
    static final int ROUND=10;
    final List<String[]> deck=new ArrayList<>();
    final Random random=new Random();
    int mode, number, score, streak, best;
    int[] order, choices;
    boolean answered;

    WordPractice(InputStream stream){
        try(BufferedReader in=new BufferedReader(new InputStreamReader(stream,"UTF-8"))){
            for(String line;(line=in.readLine())!=null;)if(!line.isEmpty())deck.add(line.split("\\|"));
        } catch(IOException e){throw new IllegalStateException(e);}
    }
    String[] daily(){
        return deck.get((Calendar.getInstance().get(Calendar.DAY_OF_YEAR)-1)%deck.size());
    }
    String[] lesson(String word){
        for(String[] row:deck)if(row[0].equalsIgnoreCase(word))return row;
        return null;
    }
    void begin(int selected){
        mode=selected;number=score=streak=best=0;
        List<Integer> list=new ArrayList<>();
        for(int i=0;i<deck.size();i++)list.add(i);
        Collections.shuffle(list,random);
        order=new int[ROUND];
        for(int i=0;i<ROUND;i++)order[i]=list.get(i);
        prepare();
    }
    void prepare(){
        answered=false;
        Set<String> options=new HashSet<>();
        List<Integer> indices=new ArrayList<>();
        options.add(answer(current()));indices.add(order[number]);
        while(indices.size()<4){
            int i=random.nextInt(deck.size());
            if(options.add(answer(deck.get(i))))indices.add(i);
        }
        Collections.shuffle(indices,random);
        choices=new int[4];
        for(int j=0;j<4;j++)choices[j]=indices.get(j);
    }
    String[] current(){return deck.get(order[number]);}
    String prompt(){
        String[] r=current();
        switch(mode){
            case 0:return r[2];
            case 1:return r[0];
            case 2:return r[3].replaceAll("(?i)\\b"+r[0]+"\\b","_____");
            case 3:return "Closest meaning of “"+r[0]+"”";
            case 4:return "Opposite of “"+r[0]+"”";
            default:return r[2]+"\n"+r[1]+"\n"+r[0].charAt(0)+"…  ·  "+r[0].length()+" letters";
        }
    }
    String answer(String[] r){return r[mode==1?1:mode==3?5:mode==4?6:0];}
    boolean check(String input){
        if(answered)return false;
        answered=true;
        boolean correct=answer(current()).equalsIgnoreCase(input.trim());
        if(correct){score++;best=Math.max(best,++streak);}else streak=0;
        return correct;
    }
}
