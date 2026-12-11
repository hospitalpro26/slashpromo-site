package com.slashpromo.app;

enum BookEdition {
    EXAM("exam-preparation","Exam Preparation","Registration + personal one-time password + owner approval","slashview.exam.preparation.approval.v1"),
    TIPS("toacs-tips","TOACS at Your Tips","Personal one-time code + owner approval · all systems","slashview.toacs.tips.approval.v1"),
    DAVIDSON("davidson-24","Davidson’s Medicine","Principles and Practice of Medicine · 24th edition","slashview.davidson.24.approval.v1"),
    OXFORD("oxford-clinical","Oxford Clinical Medicine","11th edition · 2024","slashview.oxford.clinical.approval.v1"),
    CMDT("cmdt-2026","CMDT 2026","Current Medical Diagnosis & Treatment · 65th edition","slashview.cmdt.2026.approval.v1");

    final String folder, title, subtitle, alias, access, request, owner;
    BookEdition(String slug,String title,String subtitle,String alias){
        this.title=title;this.subtitle=subtitle;this.alias=alias;folder=slug+"-private-v1";
        access="/v1/"+slug+"/access";request="/v1/"+slug+"/request";owner="/v1/owner/"+slug;
    }

    String list(boolean pending,String query,String after){
        return owner+OxfordClinicalService.listPath(pending,query,after).substring(OxfordClinicalService.OWNER.length());
    }

    boolean allows(String path){
        if(this==CMDT)for(CmdtMcqBank.Subject bank:CmdtMcqBank.Subject.values())if(bank.path.equals(path))return true;
        if(access.equals(path)||request.equals(path))return true;
        return path!=null && path.startsWith(owner) &&
                OxfordClinicalService.isJsonPath(OxfordClinicalService.OWNER+path.substring(owner.length()));
    }
}
