package com.github.AlexIllinois2.float_clock.util;

import android.text.TextUtils;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

public class ClockInfo {
    private int x;
    private int y;
    /** 横竖屏分别持久化：竖屏坐标为 x/y，横屏坐标为 landscapeX/landscapeY */
    private int landscapeX;
    private int landscapeY;
    private int textSize;
    // 文字透明度，取值 1-100（100 为完全不透明）
    private int textAlpha;
    /** 黑名单：包名列表（黑名单模式下，黑名单内的应用全屏时不显示悬浮窗） */
    private List<String> blackList;
    /** 白名单：包名列表（白名单模式下，仅白名单内的应用全屏时显示悬浮窗）。与黑名单各自独立存储，互不影响 */
    private List<String> whiteList;

    public ClockInfo(int x, int y, int textSize) {
        this(x, y, textSize, 100);
    }

    public ClockInfo(int x, int y, int textSize, int textAlpha) {
        this.x = x;
        this.y = y;
        this.textSize = textSize;
        this.textAlpha = textAlpha;
    }

    public int getX() {
        return x;
    }

    public void setX(int x) {
        this.x = x;
    }

    public int getY() {
        return y;
    }

    public void setY(int y) {
        this.y = y;
    }

    public int getLandscapeX() {
        return landscapeX;
    }

    public void setLandscapeX(int landscapeX) {
        this.landscapeX = landscapeX;
    }

    public int getLandscapeY() {
        return landscapeY;
    }

    public void setLandscapeY(int landscapeY) {
        this.landscapeY = landscapeY;
    }

    /**
     * 取指定方向的横坐标。
     * 兼容旧数据：横屏坐标尚未持久化过（为 0）时回退竖屏值，避免位置跳到屏幕左上角。
     */
    public int getXForOrientation(int orientation) {
        if (orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && landscapeX != 0) {
            return landscapeX;
        }
        return x;
    }

    /** 取指定方向的纵坐标，回退逻辑同 {@link #getXForOrientation(int)} */
    public int getYForOrientation(int orientation) {
        if (orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && landscapeY != 0) {
            return landscapeY;
        }
        return y;
    }

    public int getTextSize() {
        return textSize;
    }

    public void setTextSize(int textSize) {
        this.textSize = textSize;
    }

    public int getTextAlpha() {
        // 兼容旧版本持久化数据（无 textAlpha 字段时 Gson 会解析为 0）
        return textAlpha <= 0 ? 100 : textAlpha;
    }

    public void setTextAlpha(int textAlpha) {
        this.textAlpha = textAlpha;
    }

    public List<String> getBlackList() {
        if (blackList == null) {
            // 兼容旧版本持久化数据（无 blackList 字段时 Gson 会解析为 null）
            blackList = new ArrayList<>();
        }
        return blackList;
    }

    public void setBlackList(List<String> blackList) {
        this.blackList = blackList == null ? new ArrayList<String>() : blackList;
    }

    public List<String> getWhiteList() {
        if (whiteList == null) {
            // 兼容旧版本持久化数据（无 whiteList 字段时 Gson 会解析为 null）
            whiteList = new ArrayList<>();
        }
        return whiteList;
    }

    public void setWhiteList(List<String> whiteList) {
        this.whiteList = whiteList == null ? new ArrayList<String>() : whiteList;
    }

    public String getString() {
        return new Gson().toJson(this);
    }

    public static String getDefault() {
        return new ClockInfo(1, 1, 30, 100).getString();
    }

    public static ClockInfo getClockInfo(String json) {
        if (TextUtils.isEmpty(json)) {
            return null;
        }

        Type type = new TypeToken<ClockInfo>() {
        }.getType();
        ClockInfo clockInfo = new Gson().fromJson(json, type);
        return clockInfo;
    }
}
