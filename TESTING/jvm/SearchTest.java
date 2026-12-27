package com.omrade.alarmin;

public final class SearchTest {
    private static int cases;
    private static void test(boolean b) {
        ++cases;
        if(!b) throw new AssertionError("case " + cases);
    }
    private static void reject(Integer h, Integer m, Boolean pm) {
        try {
            new AlarmSearch(h,m,pm);
            throw new AssertionError("accepted " + h + " " + m + " " + pm);
        } catch(IllegalArgumentException expected) { test(true); }
    }
    public static void main(String[] args) {
        for(int h=0;h<24;h++) for(int m=0;m<60;m++) {
            int clock=h%12==0 ? 12 : h%12;
            AlarmSearch full=new AlarmSearch(clock,m,h>=12);
            AlarmSearch half=new AlarmSearch(clock,m,null);
            AlarmSearch numeric=new AlarmSearch(h,m,null);
            test(half.ambiguous() && !full.ambiguous());
            test(numeric.ambiguous()==(h>=1 && h<=12));
            for(int t=0;t<24;t++) {
                test(full.matches(t,m)==(h==t));
                test(half.matches(t,m)==(t==h || t==(h+12)%24));
                test(numeric.matches(t,m)==(t==h || (h>=1 && h<=12 && t==(h+12)%24)));
                test(!numeric.matches(t,(m+1)%60));
            }
            test(new AlarmSearch(null,m,null).matches(h,m));
            test(new AlarmSearch(null,null,h>=12).matches(h,m));
            test(!new AlarmSearch(null,null,h<12).matches(h,m));
        }
        reject(null,null,null); reject(-1,30,null); reject(24,30,null); reject(1,-1,true);
        reject(12,60,null); reject(0,0,true); reject(13,0,false);
        test(AlarmSearch.contains("Рабочий день","БОЧИЙ"));
        test(!AlarmSearch.contains(null,"A"));
        test(!AlarmSearch.contains("Day","%"));
        System.out.println("PASS "+cases);
    }
}
