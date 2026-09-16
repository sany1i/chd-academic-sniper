// ==UserScript==
// @name         长安大学学术活动 Token 自动捕获与一键同步助手
// @namespace    https://github.com/chd-academic-sniper
// @version      1.0
// @description  自动从长安大学学术活动平台获取 token，并支持一键同步到本地抢票助手
// @author       Antigravity
// @match        *://xshd.chd.edu.cn/*
// @match        *://*.chd.edu.cn/*
// @grant        GM_setClipboard
// @grant        GM_notification
// ==/UserScript==

(function() {
    'use strict';

    // 尝试从 URL 或 localStorage 获取 token
    function extractToken() {
        const fromStorage = localStorage.getItem('token_info');
        if (fromStorage) return fromStorage;

        const urlMatch = window.location.href.match(/[?&]token=([^&#]+)/);
        if (urlMatch && urlMatch[1]) {
            localStorage.setItem('token_info', urlMatch[1]);
            return urlMatch[1];
        }
        return null;
    }

    function createUI(token) {
        if (document.getElementById('chd-sniper-token-box')) return;

        const box = document.createElement('div');
        box.id = 'chd-sniper-token-box';
        box.style.cssText = `
            position: fixed;
            bottom: 20px;
            right: 20px;
            z-index: 999999;
            background: #ffffff;
            border: 2px solid #ae1c1c;
            border-radius: 12px;
            padding: 16px;
            box-shadow: 0 10px 25px rgba(0,0,0,0.25);
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
            width: 310px;
            color: #333;
        `;

        box.innerHTML = `
            <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom:10px;">
                <span style="font-weight:bold; color:#ae1c1c; font-size:14px;">🎯 抢票助手 Token 捕获器</span>
                <button id="chd-token-close" style="background:none; border:none; font-size:16px; cursor:pointer; color:#999;">✕</button>
            </div>
            <div style="font-size:12px; color:#666; margin-bottom:10px;">
                状态: <b style="color:#10b981;">✅ 已成功截获登录凭证！</b>
            </div>
            <input type="text" readonly value="${token}" id="chd-token-val" style="
                width: 100%;
                box-sizing: border-box;
                padding: 6px 8px;
                font-size: 11px;
                border: 1px solid #ddd;
                border-radius: 6px;
                margin-bottom: 12px;
                background: #f8f9fa;
            ">
            <div style="display:flex; gap:8px;">
                <button id="chd-btn-copy" style="
                    flex: 1;
                    background: #f3f4f6;
                    color: #374151;
                    border: 1px solid #d1d5db;
                    border-radius: 6px;
                    padding: 8px 0;
                    font-size: 12px;
                    font-weight: 600;
                    cursor: pointer;
                ">📋 复制 Token</button>
                <button id="chd-btn-sync" style="
                    flex: 1.4;
                    background: #ae1c1c;
                    color: #fff;
                    border: none;
                    border-radius: 6px;
                    padding: 8px 0;
                    font-size: 12px;
                    font-weight: 600;
                    cursor: pointer;
                ">🚀 一键推送到助手</button>
            </div>
            <div id="chd-sync-msg" style="font-size:11px; color:#10b981; margin-top:8px; text-align:center; display:none;"></div>
        `;

        document.body.appendChild(box);

        document.getElementById('chd-token-close').onclick = () => box.remove();

        // 复制按钮
        document.getElementById('chd-btn-copy').onclick = () => {
            const input = document.getElementById('chd-token-val');
            input.select();
            document.execCommand('copy');
            alert('Token 已复制到剪贴板！');
        };

        // 一键同步到本地抢票助手 (http://localhost:3000)
        document.getElementById('chd-btn-sync').onclick = async () => {
            const msgEl = document.getElementById('chd-sync-msg');
            msgEl.style.display = 'block';
            msgEl.style.color = '#f59e0b';
            msgEl.innerText = '正在推送到本地抢票系统...';

            try {
                const res = await fetch('http://localhost:3000/api/config', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ token: token })
                }).then(r => r.json());

                if (res.ok) {
                    msgEl.style.color = '#10b981';
                    msgEl.innerText = '🎉 同步成功！抢票助手已就绪！';
                } else {
                    msgEl.style.color = '#ef4444';
                    msgEl.innerText = '推送失败: ' + res.error;
                }
            } catch (err) {
                msgEl.style.color = '#ef4444';
                msgEl.innerText = '未能连接到本地抢票助手，请确认已运行 npm start';
            }
        };
    }

    // 轮询检测是否登录
    const timer = setInterval(() => {
        const token = extractToken();
        if (token) {
            clearInterval(timer);
            createUI(token);
        }
    }, 800);
})();
