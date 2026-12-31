#!/usr/bin/env python3
"""차가 보내는 값을 받아 보는 시험 도구. 차량 핫스팟에 연결한 노트북이나 폰(Termux 등)에서 실행한다.

사용: python3 receive_test.py        (끝내려면 Ctrl+C)"""
import json
import socket

PHONE_PORT = 7726


def main():
    receive_socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    receive_socket.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    receive_socket.bind(('', PHONE_PORT))
    print(f'UDP {PHONE_PORT} 에서 기다리는 중…', flush=True)
    last_session, last_sequence = None, 0
    while True:
        packet_bytes, sender_address = receive_socket.recvfrom(2048)
        try:
            packet = json.loads(packet_bytes)
        except ValueError:
            continue
        if not isinstance(packet, dict) or packet.get('type') != 'safedrive-car':
            continue
        # 같은 값이 직접 전송과 브로드캐스트로 두 번 올 수 있어 순번으로 거른다
        if packet['session'] == last_session and packet['seq'] <= last_sequence:
            continue
        last_session, last_sequence = packet['session'], packet['seq']
        receive_socket.sendto(f'SAFEDRIVE_ACK {packet["seq"]}'.encode(), sender_address)
        print(f'#{packet["seq"]} 위도 {packet["latitude"]} 경도 {packet["longitude"]} 고도 {packet["altitudeM"]} m'
              f' | 위성 {packet.get("satellitesUsed")} 위치 믿음 {packet.get("positionTrusted")}'
              f' | 차속 {packet["speedKmh"]} km/h ({packet["speedSource"]})', flush=True)


if __name__ == '__main__':
    try:
        main()
    except KeyboardInterrupt:
        pass
