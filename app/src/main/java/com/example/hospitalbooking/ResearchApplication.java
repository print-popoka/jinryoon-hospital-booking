package com.example.hospitalbooking;

import android.app.Application;

import com.example.hospitalbooking.lab.ResearchSessionController;

/**
 * 세션 초기화 자리 (인계 v3 1절: 새 세션의 첫 화면을 만들기 전에 한 번). 프로세스가 새로 뜰 때마다 여기서만 정한다.
 * 연구 모드에서는 DefectFlags 가 BuildConfig.DEFECTS_ON 그대로이고 화면·후보에 더해지는 것이 없다.
 */
public class ResearchApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ResearchSessionController.init(this);
    }
}
