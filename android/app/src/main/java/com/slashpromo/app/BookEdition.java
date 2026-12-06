package com.slashpromo.app;

enum BookEdition {
    DAVIDSON("davidson-24","Davidson’s Medicine","Principles and Practice of Medicine · 24th edition","slashview.cmdt.2026.approval.v1","cmdt-2026"),
    OXFORD("oxford-clinical","Oxford Clinical Medicine","11th edition · 2024","slashview.oxford.clinical.approval.v1"),
    CMDT("cmdt-2026","CMDT 2026","Current Medical Diagnosis & Treatment · 65th edition","slashview.cmdt.2026.approval.v1");

    final String folder, title, subtitle, alias, access, request, owner;
    BookEdition(String slug,String title,String subtitle,String alias){
        this(slug,title,subtitle,alias,slug);
    }
    BookEdition(String slug,String title,String subtitle,String alias,String approvalSlug){
        this.title=title;this.subtitle=subtitle;this.alias=alias;folder=slug+"-private-v1";
        access="/v1/"+approvalSlug+"/access";request="/v1/"+approvalSlug+"/request";owner="/v1/owner/"+approvalSlug;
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
