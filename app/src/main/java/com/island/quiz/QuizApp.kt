package com.island.quiz

import android.app.Application

/** 全局初始化：强制 IPv4（部分校园网/家宽的 IPv6 出口坏死且 Java 栈不回退，浏览器双栈择优所以没事） */
class QuizApp : Application() {
    companion object { lateinit var instance: QuizApp; private set }
    override fun onCreate() {
        super.onCreate()
        instance = this
    }
}
