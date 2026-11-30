/**
 * CSV 데이터(cafe, menu_category, menu, menu_option_group, menu_option, sale_combination)에서 생성된 카페별 메뉴 카탈로그
 */

export interface CatalogOption {
  optionId: number;
  name: string;
  extraPrice: number;
  isDefault: boolean;
}

export interface CatalogOptionGroup {
  groupId: number;
  name: string; // '온도' | '사이즈'
  options: CatalogOption[];
}

export interface CatalogCombination {
  tempOptionId: number | null;
  sizeOptionId: number | null;
  price: number;
}

export interface CatalogMenu {
  menuId: number;
  sourceMenuId: string;
  category: string;
  name: string;
  basePrice: number;
  aliases: string[];
  optionGroups: CatalogOptionGroup[];
  combinations: CatalogCombination[];
}

export interface CatalogCafe {
  cafeId: number;
  sourceCafeId: string;
  name: string;
  address: string;
  menus: CatalogMenu[];
}

export const CAFE_CATALOG: CatalogCafe[] = [
  {
    "cafeId": 1,
    "sourceCafeId": "CAFE001",
    "name": "빽다방 성남가천대역점",
    "address": "경기도 성남시 수정구 성남대로 1330",
    "menus": [
      {
        "menuId": 1101,
        "sourceMenuId": "PK001",
        "category": "커피",
        "name": "더블에스프레소",
        "basePrice": 1700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11001,
            "name": "온도",
            "options": [
              {
                "optionId": 110001,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110001,
            "sizeOptionId": null,
            "price": 1700
          }
        ]
      },
      {
        "menuId": 1102,
        "sourceMenuId": "PK002",
        "category": "커피",
        "name": "아메리카노",
        "basePrice": 1700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11002,
            "name": "온도",
            "options": [
              {
                "optionId": 110002,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110003,
                "name": "ICE",
                "extraPrice": 300,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110002,
            "sizeOptionId": null,
            "price": 1700
          },
          {
            "tempOptionId": 110003,
            "sizeOptionId": null,
            "price": 2000
          }
        ]
      },
      {
        "menuId": 1103,
        "sourceMenuId": "PK003",
        "category": "커피",
        "name": "빽사이즈 아메리카노",
        "basePrice": 3300,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11003,
            "name": "온도",
            "options": [
              {
                "optionId": 110004,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110004,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 1104,
        "sourceMenuId": "PK004",
        "category": "커피",
        "name": "카페라떼",
        "basePrice": 3200,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11004,
            "name": "온도",
            "options": [
              {
                "optionId": 110005,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110006,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110005,
            "sizeOptionId": null,
            "price": 3200
          },
          {
            "tempOptionId": 110006,
            "sizeOptionId": null,
            "price": 3200
          }
        ]
      },
      {
        "menuId": 1105,
        "sourceMenuId": "PK005",
        "category": "커피",
        "name": "아이스크림 카페라떼",
        "basePrice": 4000,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11005,
            "name": "온도",
            "options": [
              {
                "optionId": 110007,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110007,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1106,
        "sourceMenuId": "PK006",
        "category": "커피",
        "name": "빽사이즈 카페라떼",
        "basePrice": 4800,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11006,
            "name": "온도",
            "options": [
              {
                "optionId": 110008,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110008,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1107,
        "sourceMenuId": "PK007",
        "category": "커피",
        "name": "시그니처 딥크림라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11007,
            "name": "온도",
            "options": [
              {
                "optionId": 110009,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110010,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110009,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110010,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1108,
        "sourceMenuId": "PK008",
        "category": "커피",
        "name": "스몰사이즈 시그니처 딥크림라떼",
        "basePrice": 3200,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11008,
            "name": "온도",
            "options": [
              {
                "optionId": 110011,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110011,
            "sizeOptionId": null,
            "price": 3200
          }
        ]
      },
      {
        "menuId": 1109,
        "sourceMenuId": "PK009",
        "category": "커피",
        "name": "챔피언스 블랙벨벳라떼",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11009,
            "name": "온도",
            "options": [
              {
                "optionId": 110012,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110013,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110012,
            "sizeOptionId": null,
            "price": 5000
          },
          {
            "tempOptionId": 110013,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1110,
        "sourceMenuId": "PK010",
        "category": "커피",
        "name": "코코넛카페라떼",
        "basePrice": 4500,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11010,
            "name": "온도",
            "options": [
              {
                "optionId": 110014,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110015,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110014,
            "sizeOptionId": null,
            "price": 4500
          },
          {
            "tempOptionId": 110015,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1111,
        "sourceMenuId": "PK011",
        "category": "커피",
        "name": "챔피언스 유자 아메리카노",
        "basePrice": 4000,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11011,
            "name": "온도",
            "options": [
              {
                "optionId": 110016,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110016,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1112,
        "sourceMenuId": "PK012",
        "category": "커피",
        "name": "챔피언스 유자셔벗 아메리카노",
        "basePrice": 4700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11012,
            "name": "온도",
            "options": [
              {
                "optionId": 110017,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110017,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 1113,
        "sourceMenuId": "PK013",
        "category": "커피",
        "name": "원조커피크림 라떼",
        "basePrice": 4500,
        "aliases": [
          "원조"
        ],
        "optionGroups": [
          {
            "groupId": 11013,
            "name": "온도",
            "options": [
              {
                "optionId": 110018,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110018,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1114,
        "sourceMenuId": "PK014",
        "category": "커피",
        "name": "원조커피크림 미숫가루",
        "basePrice": 4500,
        "aliases": [
          "원조"
        ],
        "optionGroups": [
          {
            "groupId": 11014,
            "name": "온도",
            "options": [
              {
                "optionId": 110019,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110019,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1115,
        "sourceMenuId": "PK015",
        "category": "커피",
        "name": "에어폼 아메리카노",
        "basePrice": 2200,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11015,
            "name": "온도",
            "options": [
              {
                "optionId": 110020,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110020,
            "sizeOptionId": null,
            "price": 2200
          }
        ]
      },
      {
        "menuId": 1116,
        "sourceMenuId": "PK016",
        "category": "커피",
        "name": "꿀 아메리카노",
        "basePrice": 2700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11016,
            "name": "온도",
            "options": [
              {
                "optionId": 110021,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110022,
                "name": "ICE",
                "extraPrice": 300,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110021,
            "sizeOptionId": null,
            "price": 2700
          },
          {
            "tempOptionId": 110022,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 1117,
        "sourceMenuId": "PK017",
        "category": "커피",
        "name": "헤이즐넛 아메리카노",
        "basePrice": 2200,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11017,
            "name": "온도",
            "options": [
              {
                "optionId": 110023,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110024,
                "name": "ICE",
                "extraPrice": 300,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110023,
            "sizeOptionId": null,
            "price": 2200
          },
          {
            "tempOptionId": 110024,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1118,
        "sourceMenuId": "PK018",
        "category": "커피",
        "name": "제로슈거 납작복숭아 아.샷.추",
        "basePrice": 3400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11018,
            "name": "온도",
            "options": [
              {
                "optionId": 110025,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110025,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 1119,
        "sourceMenuId": "PK019",
        "category": "커피",
        "name": "아이스티 샷추가(아.샷.추)",
        "basePrice": 3400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11019,
            "name": "온도",
            "options": [
              {
                "optionId": 110026,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110026,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 1120,
        "sourceMenuId": "PK020",
        "category": "커피",
        "name": "빽사이즈 아이스티 샷추가(아.샷.추)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11020,
            "name": "온도",
            "options": [
              {
                "optionId": 110027,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110027,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1121,
        "sourceMenuId": "PK021",
        "category": "커피",
        "name": "원조커피",
        "basePrice": 2500,
        "aliases": [
          "원조"
        ],
        "optionGroups": [
          {
            "groupId": 11021,
            "name": "온도",
            "options": [
              {
                "optionId": 110028,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110029,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110028,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 110029,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1122,
        "sourceMenuId": "PK022",
        "category": "커피",
        "name": "빽사이즈 원조커피",
        "basePrice": 3500,
        "aliases": [
          "원조"
        ],
        "optionGroups": [
          {
            "groupId": 11022,
            "name": "온도",
            "options": [
              {
                "optionId": 110030,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110030,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1123,
        "sourceMenuId": "PK023",
        "category": "커피",
        "name": "헤이즐넛라떼",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11023,
            "name": "온도",
            "options": [
              {
                "optionId": 110031,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110032,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110031,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110032,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1124,
        "sourceMenuId": "PK024",
        "category": "커피",
        "name": "바닐라라떼",
        "basePrice": 3700,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 11024,
            "name": "온도",
            "options": [
              {
                "optionId": 110033,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110034,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110033,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110034,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1125,
        "sourceMenuId": "PK025",
        "category": "커피",
        "name": "아이스크림 바닐라라떼",
        "basePrice": 4500,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 11025,
            "name": "온도",
            "options": [
              {
                "optionId": 110035,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110035,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1126,
        "sourceMenuId": "PK026",
        "category": "커피",
        "name": "빽사이즈 바닐라라떼",
        "basePrice": 6500,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 11026,
            "name": "온도",
            "options": [
              {
                "optionId": 110036,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110036,
            "sizeOptionId": null,
            "price": 6500
          }
        ]
      },
      {
        "menuId": 1127,
        "sourceMenuId": "PK027",
        "category": "커피",
        "name": "카라멜마키아또",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11027,
            "name": "온도",
            "options": [
              {
                "optionId": 110037,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110038,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110037,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110038,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1128,
        "sourceMenuId": "PK028",
        "category": "커피",
        "name": "카페모카",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11028,
            "name": "온도",
            "options": [
              {
                "optionId": 110039,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110040,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110039,
            "sizeOptionId": null,
            "price": 3900
          },
          {
            "tempOptionId": 110040,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 1129,
        "sourceMenuId": "PK029",
        "category": "커피",
        "name": "아이스크림 카페모카",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11029,
            "name": "온도",
            "options": [
              {
                "optionId": 110041,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110041,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 1130,
        "sourceMenuId": "PK030",
        "category": "커피",
        "name": "달달연유라떼",
        "basePrice": 3700,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 11030,
            "name": "온도",
            "options": [
              {
                "optionId": 110042,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110043,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110042,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110043,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1131,
        "sourceMenuId": "PK031",
        "category": "커피",
        "name": "바나나카페라떼",
        "basePrice": 4100,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11031,
            "name": "온도",
            "options": [
              {
                "optionId": 110044,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110045,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110044,
            "sizeOptionId": null,
            "price": 4100
          },
          {
            "tempOptionId": 110045,
            "sizeOptionId": null,
            "price": 4100
          }
        ]
      },
      {
        "menuId": 1132,
        "sourceMenuId": "PK032",
        "category": "커피",
        "name": "아이스티 샷. 망고 추가 (아.샷.망.추)",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11032,
            "name": "온도",
            "options": [
              {
                "optionId": 110046,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110046,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 1133,
        "sourceMenuId": "PK033",
        "category": "커피",
        "name": "빽사이즈 아이스티 샷. 망고 추가 (아.샷.망.추)",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11033,
            "name": "온도",
            "options": [
              {
                "optionId": 110047,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110047,
            "sizeOptionId": null,
            "price": 6500
          }
        ]
      },
      {
        "menuId": 1134,
        "sourceMenuId": "PK034",
        "category": "커피",
        "name": "생크림 아메리카노",
        "basePrice": 3300,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 11034,
            "name": "온도",
            "options": [
              {
                "optionId": 110048,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110048,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 1135,
        "sourceMenuId": "PK035",
        "category": "커피",
        "name": "생크림 카페라떼",
        "basePrice": 4500,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11035,
            "name": "온도",
            "options": [
              {
                "optionId": 110049,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110049,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1136,
        "sourceMenuId": "PK036",
        "category": "커피",
        "name": "피스타치오 생크림 카페라떼",
        "basePrice": 4800,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11036,
            "name": "온도",
            "options": [
              {
                "optionId": 110050,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110050,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1137,
        "sourceMenuId": "PK037",
        "category": "커피",
        "name": "콜드브루",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11037,
            "name": "온도",
            "options": [
              {
                "optionId": 110051,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110052,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110051,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 110052,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1138,
        "sourceMenuId": "PK038",
        "category": "커피",
        "name": "콜드브루라떼",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11038,
            "name": "온도",
            "options": [
              {
                "optionId": 110053,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110054,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110053,
            "sizeOptionId": null,
            "price": 4500
          },
          {
            "tempOptionId": 110054,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1139,
        "sourceMenuId": "PK039",
        "category": "커피",
        "name": "콜드브루 흑당라떼",
        "basePrice": 5500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11039,
            "name": "온도",
            "options": [
              {
                "optionId": 110055,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110056,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110055,
            "sizeOptionId": null,
            "price": 5500
          },
          {
            "tempOptionId": 110056,
            "sizeOptionId": null,
            "price": 5500
          }
        ]
      },
      {
        "menuId": 1140,
        "sourceMenuId": "PK040",
        "category": "커피",
        "name": "콜드브루 연유라떼",
        "basePrice": 5500,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 11040,
            "name": "온도",
            "options": [
              {
                "optionId": 110057,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110058,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110057,
            "sizeOptionId": null,
            "price": 5500
          },
          {
            "tempOptionId": 110058,
            "sizeOptionId": null,
            "price": 5500
          }
        ]
      },
      {
        "menuId": 1141,
        "sourceMenuId": "PK041",
        "category": "커피",
        "name": "디카페인 콜드브루",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11041,
            "name": "온도",
            "options": [
              {
                "optionId": 110059,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110060,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110059,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 110060,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1142,
        "sourceMenuId": "PK042",
        "category": "커피",
        "name": "디카페인 콜드브루라떼",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11042,
            "name": "온도",
            "options": [
              {
                "optionId": 110061,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110062,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110061,
            "sizeOptionId": null,
            "price": 4500
          },
          {
            "tempOptionId": 110062,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1143,
        "sourceMenuId": "PK043",
        "category": "커피",
        "name": "디카페인 콜드브루흑당라떼",
        "basePrice": 5500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11043,
            "name": "온도",
            "options": [
              {
                "optionId": 110063,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110064,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110063,
            "sizeOptionId": null,
            "price": 5500
          },
          {
            "tempOptionId": 110064,
            "sizeOptionId": null,
            "price": 5500
          }
        ]
      },
      {
        "menuId": 1144,
        "sourceMenuId": "PK044",
        "category": "커피",
        "name": "디카페인 콜드브루연유라떼",
        "basePrice": 5500,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 11044,
            "name": "온도",
            "options": [
              {
                "optionId": 110065,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110066,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110065,
            "sizeOptionId": null,
            "price": 5500
          },
          {
            "tempOptionId": 110066,
            "sizeOptionId": null,
            "price": 5500
          }
        ]
      },
      {
        "menuId": 1145,
        "sourceMenuId": "PK045",
        "category": "음료",
        "name": "씨앗호떡라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11045,
            "name": "온도",
            "options": [
              {
                "optionId": 110067,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110068,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110067,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 110068,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1146,
        "sourceMenuId": "PK046",
        "category": "음료",
        "name": "호지차라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11046,
            "name": "온도",
            "options": [
              {
                "optionId": 110069,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110070,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110069,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110070,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1147,
        "sourceMenuId": "PK047",
        "category": "음료",
        "name": "우리쌀라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11047,
            "name": "온도",
            "options": [
              {
                "optionId": 110071,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110072,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110071,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 110072,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1148,
        "sourceMenuId": "PK048",
        "category": "음료",
        "name": "토피넛라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11048,
            "name": "온도",
            "options": [
              {
                "optionId": 110073,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110074,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110073,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110074,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1149,
        "sourceMenuId": "PK049",
        "category": "음료",
        "name": "뱅쇼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11049,
            "name": "온도",
            "options": [
              {
                "optionId": 110075,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110076,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110075,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110076,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1150,
        "sourceMenuId": "PK050",
        "category": "음료",
        "name": "블랙벨벳 말차라떼",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11050,
            "name": "온도",
            "options": [
              {
                "optionId": 110077,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110078,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110077,
            "sizeOptionId": null,
            "price": 5000
          },
          {
            "tempOptionId": 110078,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1151,
        "sourceMenuId": "PK051",
        "category": "음료",
        "name": "고구마라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11051,
            "name": "온도",
            "options": [
              {
                "optionId": 110079,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110080,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110079,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110080,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1152,
        "sourceMenuId": "PK052",
        "category": "음료",
        "name": "꿀밤라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11052,
            "name": "온도",
            "options": [
              {
                "optionId": 110081,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110082,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110081,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110082,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1153,
        "sourceMenuId": "PK053",
        "category": "음료",
        "name": "대추라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11053,
            "name": "온도",
            "options": [
              {
                "optionId": 110083,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110084,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110083,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 110084,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1154,
        "sourceMenuId": "PK054",
        "category": "음료",
        "name": "수정과",
        "basePrice": 2700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11054,
            "name": "온도",
            "options": [
              {
                "optionId": 110085,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110086,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110085,
            "sizeOptionId": null,
            "price": 2700
          },
          {
            "tempOptionId": 110086,
            "sizeOptionId": null,
            "price": 2700
          }
        ]
      },
      {
        "menuId": 1155,
        "sourceMenuId": "PK055",
        "category": "음료",
        "name": "수정과(탄산)",
        "basePrice": 3200,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11055,
            "name": "온도",
            "options": [
              {
                "optionId": 110087,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110087,
            "sizeOptionId": null,
            "price": 3200
          }
        ]
      },
      {
        "menuId": 1156,
        "sourceMenuId": "PK056",
        "category": "음료",
        "name": "아이스크러시 포도",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11056,
            "name": "온도",
            "options": [
              {
                "optionId": 110088,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110088,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1157,
        "sourceMenuId": "PK057",
        "category": "음료",
        "name": "아이스크러시 복숭아",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11057,
            "name": "온도",
            "options": [
              {
                "optionId": 110089,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110089,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1158,
        "sourceMenuId": "PK058",
        "category": "음료",
        "name": "아이스크러시 멜론",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11058,
            "name": "온도",
            "options": [
              {
                "optionId": 110090,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110090,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1159,
        "sourceMenuId": "PK059",
        "category": "음료",
        "name": "민트초코라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11059,
            "name": "온도",
            "options": [
              {
                "optionId": 110091,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110092,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110091,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110092,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1160,
        "sourceMenuId": "PK060",
        "category": "음료",
        "name": "우베라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11060,
            "name": "온도",
            "options": [
              {
                "optionId": 110093,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110093,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1161,
        "sourceMenuId": "PK061",
        "category": "음료",
        "name": "아이스크림 우베라떼",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11061,
            "name": "온도",
            "options": [
              {
                "optionId": 110094,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110094,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1162,
        "sourceMenuId": "PK062",
        "category": "음료",
        "name": "생크림 우베라떼",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11062,
            "name": "온도",
            "options": [
              {
                "optionId": 110095,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110095,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1163,
        "sourceMenuId": "PK063",
        "category": "음료",
        "name": "피스타치오 생크림 초코라떼",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11063,
            "name": "온도",
            "options": [
              {
                "optionId": 110096,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110096,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1164,
        "sourceMenuId": "PK064",
        "category": "음료",
        "name": "말차크림라떼",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11064,
            "name": "온도",
            "options": [
              {
                "optionId": 110097,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110097,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1165,
        "sourceMenuId": "PK065",
        "category": "음료",
        "name": "율무아몬드라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11065,
            "name": "온도",
            "options": [
              {
                "optionId": 110098,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110099,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110098,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110099,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1166,
        "sourceMenuId": "PK066",
        "category": "음료",
        "name": "율무라떼",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11066,
            "name": "온도",
            "options": [
              {
                "optionId": 110100,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110101,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110100,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 110101,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 1167,
        "sourceMenuId": "PK067",
        "category": "음료",
        "name": "식혜",
        "basePrice": 2700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11067,
            "name": "온도",
            "options": [
              {
                "optionId": 110102,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110102,
            "sizeOptionId": null,
            "price": 2700
          }
        ]
      },
      {
        "menuId": 1168,
        "sourceMenuId": "PK068",
        "category": "음료",
        "name": "빽사이즈 식혜",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11068,
            "name": "온도",
            "options": [
              {
                "optionId": 110103,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110103,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1169,
        "sourceMenuId": "PK069",
        "category": "음료",
        "name": "청포도플라워",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11069,
            "name": "온도",
            "options": [
              {
                "optionId": 110104,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110104,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1170,
        "sourceMenuId": "PK070",
        "category": "음료",
        "name": "딸기라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11070,
            "name": "온도",
            "options": [
              {
                "optionId": 110105,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110105,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1171,
        "sourceMenuId": "PK071",
        "category": "음료",
        "name": "빽사이즈 딸기라떼",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11071,
            "name": "온도",
            "options": [
              {
                "optionId": 110106,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110106,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1172,
        "sourceMenuId": "PK072",
        "category": "음료",
        "name": "바나나라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11072,
            "name": "온도",
            "options": [
              {
                "optionId": 110107,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110108,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110107,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110108,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1173,
        "sourceMenuId": "PK073",
        "category": "음료",
        "name": "초코라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11073,
            "name": "온도",
            "options": [
              {
                "optionId": 110109,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110110,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110109,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110110,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1174,
        "sourceMenuId": "PK074",
        "category": "음료",
        "name": "빽사이즈 초코라떼",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11074,
            "name": "온도",
            "options": [
              {
                "optionId": 110111,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110111,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1175,
        "sourceMenuId": "PK075",
        "category": "음료",
        "name": "말차라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11075,
            "name": "온도",
            "options": [
              {
                "optionId": 110112,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110113,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110112,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 110113,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1176,
        "sourceMenuId": "PK076",
        "category": "음료",
        "name": "미숫가루(물)",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11076,
            "name": "온도",
            "options": [
              {
                "optionId": 110114,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110114,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 1177,
        "sourceMenuId": "PK077",
        "category": "음료",
        "name": "미숫가루(우유)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11077,
            "name": "온도",
            "options": [
              {
                "optionId": 110115,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110115,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1178,
        "sourceMenuId": "PK078",
        "category": "음료",
        "name": "미숫가루(두유)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11078,
            "name": "온도",
            "options": [
              {
                "optionId": 110116,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110116,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1179,
        "sourceMenuId": "PK079",
        "category": "음료",
        "name": "빽사이즈 미숫가루(물)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11079,
            "name": "온도",
            "options": [
              {
                "optionId": 110117,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110117,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1180,
        "sourceMenuId": "PK080",
        "category": "음료",
        "name": "빽사이즈 미숫가루(우유)",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11080,
            "name": "온도",
            "options": [
              {
                "optionId": 110118,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110118,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1181,
        "sourceMenuId": "PK081",
        "category": "음료",
        "name": "쌍화라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11081,
            "name": "온도",
            "options": [
              {
                "optionId": 110119,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110120,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110119,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 110120,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1182,
        "sourceMenuId": "PK082",
        "category": "음료",
        "name": "스팀우유",
        "basePrice": 2000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11082,
            "name": "온도",
            "options": [
              {
                "optionId": 110121,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110121,
            "sizeOptionId": null,
            "price": 2000
          }
        ]
      },
      {
        "menuId": 1183,
        "sourceMenuId": "PK083",
        "category": "음료",
        "name": "우유",
        "basePrice": 2000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11083,
            "name": "온도",
            "options": [
              {
                "optionId": 110122,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110122,
            "sizeOptionId": null,
            "price": 2000
          }
        ]
      },
      {
        "menuId": 1184,
        "sourceMenuId": "PK084",
        "category": "저당",
        "name": "저당사과젤리 매실티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11084,
            "name": "온도",
            "options": [
              {
                "optionId": 110123,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110123,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1185,
        "sourceMenuId": "PK085",
        "category": "저당",
        "name": "저당사과젤리 매실에이드",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11085,
            "name": "온도",
            "options": [
              {
                "optionId": 110124,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110124,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1186,
        "sourceMenuId": "PK086",
        "category": "저당",
        "name": "제로슈거 매실티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11086,
            "name": "온도",
            "options": [
              {
                "optionId": 110125,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110126,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110125,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110126,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1187,
        "sourceMenuId": "PK087",
        "category": "저당",
        "name": "제로슈거 납작복숭아 아이스티",
        "basePrice": 2800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11087,
            "name": "온도",
            "options": [
              {
                "optionId": 110127,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110127,
            "sizeOptionId": null,
            "price": 2800
          }
        ]
      },
      {
        "menuId": 1188,
        "sourceMenuId": "PK088",
        "category": "저당",
        "name": "제로슈거 레모네이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11088,
            "name": "온도",
            "options": [
              {
                "optionId": 110128,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110128,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1189,
        "sourceMenuId": "PK089",
        "category": "저당",
        "name": "제로슈거 자몽에이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11089,
            "name": "온도",
            "options": [
              {
                "optionId": 110129,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110129,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1190,
        "sourceMenuId": "PK090",
        "category": "저당",
        "name": "제로슈거 레몬티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11090,
            "name": "온도",
            "options": [
              {
                "optionId": 110130,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110131,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110130,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110131,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1191,
        "sourceMenuId": "PK091",
        "category": "저당",
        "name": "제로슈거 자몽티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11091,
            "name": "온도",
            "options": [
              {
                "optionId": 110132,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110133,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110132,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110133,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1192,
        "sourceMenuId": "PK092",
        "category": "빽스치노",
        "name": "씨앗호떡 빽스치노(베이직)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11092,
            "name": "온도",
            "options": [
              {
                "optionId": 110134,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110134,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1193,
        "sourceMenuId": "PK093",
        "category": "빽스치노",
        "name": "씨앗호떡 빽스치노(소프트)",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11093,
            "name": "온도",
            "options": [
              {
                "optionId": 110135,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110135,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1194,
        "sourceMenuId": "PK094",
        "category": "빽스치노",
        "name": "블랙벨벳 자바칩빽스치노(베이직)",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11094,
            "name": "온도",
            "options": [
              {
                "optionId": 110136,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110136,
            "sizeOptionId": null,
            "price": 5300
          }
        ]
      },
      {
        "menuId": 1195,
        "sourceMenuId": "PK095",
        "category": "빽스치노",
        "name": "블랙벨벳 자바칩빽스치노(소프트)",
        "basePrice": 5800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11095,
            "name": "온도",
            "options": [
              {
                "optionId": 110137,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110137,
            "sizeOptionId": null,
            "price": 5800
          }
        ]
      },
      {
        "menuId": 1196,
        "sourceMenuId": "PK096",
        "category": "빽스치노",
        "name": "민트초코빽스치노(베이직)",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11096,
            "name": "온도",
            "options": [
              {
                "optionId": 110138,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110138,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1197,
        "sourceMenuId": "PK097",
        "category": "빽스치노",
        "name": "민트초코빽스치노(소프트)",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11097,
            "name": "온도",
            "options": [
              {
                "optionId": 110139,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110139,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1198,
        "sourceMenuId": "PK098",
        "category": "빽스치노",
        "name": "바닐라 빽스치노(베이직)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11098,
            "name": "온도",
            "options": [
              {
                "optionId": 110140,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110140,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1199,
        "sourceMenuId": "PK099",
        "category": "빽스치노",
        "name": "바닐라 빽스치노(소프트)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11099,
            "name": "온도",
            "options": [
              {
                "optionId": 110141,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110141,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1200,
        "sourceMenuId": "PK100",
        "category": "빽스치노",
        "name": "바닐라커피 빽스치노(베이직)",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11100,
            "name": "온도",
            "options": [
              {
                "optionId": 110142,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110142,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1201,
        "sourceMenuId": "PK101",
        "category": "빽스치노",
        "name": "바닐라커피 빽스치노(소프트)",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11101,
            "name": "온도",
            "options": [
              {
                "optionId": 110143,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110143,
            "sizeOptionId": null,
            "price": 5300
          }
        ]
      },
      {
        "menuId": 1202,
        "sourceMenuId": "PK102",
        "category": "빽스치노",
        "name": "딸기바나나빽스치노(베이직)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11102,
            "name": "온도",
            "options": [
              {
                "optionId": 110144,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110144,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1203,
        "sourceMenuId": "PK103",
        "category": "빽스치노",
        "name": "딸기바나나빽스치노(소프트)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11103,
            "name": "온도",
            "options": [
              {
                "optionId": 110145,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110145,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1204,
        "sourceMenuId": "PK104",
        "category": "빽스치노",
        "name": "초코바나나빽스치노(베이직)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11104,
            "name": "온도",
            "options": [
              {
                "optionId": 110146,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110146,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1205,
        "sourceMenuId": "PK105",
        "category": "빽스치노",
        "name": "초코바나나빽스치노(소프트)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11105,
            "name": "온도",
            "options": [
              {
                "optionId": 110147,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110147,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1206,
        "sourceMenuId": "PK106",
        "category": "빽스치노",
        "name": "말차빽스치노(베이직)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11106,
            "name": "온도",
            "options": [
              {
                "optionId": 110148,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110148,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1207,
        "sourceMenuId": "PK107",
        "category": "빽스치노",
        "name": "말차빽스치노(소프트)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11107,
            "name": "온도",
            "options": [
              {
                "optionId": 110149,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110149,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1208,
        "sourceMenuId": "PK108",
        "category": "빽스치노",
        "name": "원조빽스치노(베이직)",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11108,
            "name": "온도",
            "options": [
              {
                "optionId": 110150,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110150,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 1209,
        "sourceMenuId": "PK109",
        "category": "빽스치노",
        "name": "원조빽스치노(소프트)",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11109,
            "name": "온도",
            "options": [
              {
                "optionId": 110151,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110151,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1210,
        "sourceMenuId": "PK110",
        "category": "빽스치노",
        "name": "쿠키크런치빽스치노(베이직)",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11110,
            "name": "온도",
            "options": [
              {
                "optionId": 110152,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110152,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1211,
        "sourceMenuId": "PK111",
        "category": "빽스치노",
        "name": "쿠키크런치빽스치노(소프트)",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11111,
            "name": "온도",
            "options": [
              {
                "optionId": 110153,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110153,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1212,
        "sourceMenuId": "PK112",
        "category": "빽스치노",
        "name": "피스타치오빽스치노(베이직)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11112,
            "name": "온도",
            "options": [
              {
                "optionId": 110154,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110154,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1213,
        "sourceMenuId": "PK113",
        "category": "빽스치노",
        "name": "피스타치오빽스치노(소프트)",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11113,
            "name": "온도",
            "options": [
              {
                "optionId": 110155,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110155,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1214,
        "sourceMenuId": "PK114",
        "category": "빽스치노",
        "name": "초코빽스치노(베이직)",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11114,
            "name": "온도",
            "options": [
              {
                "optionId": 110156,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110156,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1215,
        "sourceMenuId": "PK115",
        "category": "빽스치노",
        "name": "초코빽스치노(소프트)",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11115,
            "name": "온도",
            "options": [
              {
                "optionId": 110157,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110157,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1216,
        "sourceMenuId": "PK116",
        "category": "빽스치노",
        "name": "딸기빽스치노(베이직)",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11116,
            "name": "온도",
            "options": [
              {
                "optionId": 110158,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110158,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1217,
        "sourceMenuId": "PK117",
        "category": "빽스치노",
        "name": "딸기빽스치노(소프트)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11117,
            "name": "온도",
            "options": [
              {
                "optionId": 110159,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110159,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1218,
        "sourceMenuId": "PK118",
        "category": "주스/에이드",
        "name": "포도주스",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11118,
            "name": "온도",
            "options": [
              {
                "optionId": 110160,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110160,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1219,
        "sourceMenuId": "PK119",
        "category": "주스/에이드",
        "name": "복숭아주스",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11119,
            "name": "온도",
            "options": [
              {
                "optionId": 110161,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110161,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1220,
        "sourceMenuId": "PK120",
        "category": "주스/에이드",
        "name": "포도 소다",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11120,
            "name": "온도",
            "options": [
              {
                "optionId": 110162,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110162,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1221,
        "sourceMenuId": "PK121",
        "category": "주스/에이드",
        "name": "복숭아 소다",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11121,
            "name": "온도",
            "options": [
              {
                "optionId": 110163,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110163,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1222,
        "sourceMenuId": "PK122",
        "category": "주스/에이드",
        "name": "멜론 소다",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11122,
            "name": "온도",
            "options": [
              {
                "optionId": 110164,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110164,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1223,
        "sourceMenuId": "PK123",
        "category": "주스/에이드",
        "name": "체리콕콕",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11123,
            "name": "온도",
            "options": [
              {
                "optionId": 110165,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110165,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1224,
        "sourceMenuId": "PK124",
        "category": "주스/에이드",
        "name": "깔라만시에이드",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11124,
            "name": "온도",
            "options": [
              {
                "optionId": 110166,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110166,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1225,
        "sourceMenuId": "PK125",
        "category": "주스/에이드",
        "name": "레모네이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11125,
            "name": "온도",
            "options": [
              {
                "optionId": 110167,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110167,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1226,
        "sourceMenuId": "PK126",
        "category": "주스/에이드",
        "name": "자몽에이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11126,
            "name": "온도",
            "options": [
              {
                "optionId": 110168,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110168,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1227,
        "sourceMenuId": "PK127",
        "category": "주스/에이드",
        "name": "청포도에이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11127,
            "name": "온도",
            "options": [
              {
                "optionId": 110169,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110169,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1228,
        "sourceMenuId": "PK128",
        "category": "주스/에이드",
        "name": "유자에이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11128,
            "name": "온도",
            "options": [
              {
                "optionId": 110170,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110170,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1229,
        "sourceMenuId": "PK129",
        "category": "주스/에이드",
        "name": "복숭아에이드",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11129,
            "name": "온도",
            "options": [
              {
                "optionId": 110171,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110171,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1230,
        "sourceMenuId": "PK130",
        "category": "주스/에이드",
        "name": "딸기에이드",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11130,
            "name": "온도",
            "options": [
              {
                "optionId": 110172,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110172,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1231,
        "sourceMenuId": "PK131",
        "category": "주스/에이드",
        "name": "토마토주스",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11131,
            "name": "온도",
            "options": [
              {
                "optionId": 110173,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110173,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1232,
        "sourceMenuId": "PK132",
        "category": "주스/에이드",
        "name": "우리수박주스",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11132,
            "name": "온도",
            "options": [
              {
                "optionId": 110174,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110174,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1233,
        "sourceMenuId": "PK133",
        "category": "주스/에이드",
        "name": "체리주스",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11133,
            "name": "온도",
            "options": [
              {
                "optionId": 110175,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110175,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 1234,
        "sourceMenuId": "PK134",
        "category": "주스/에이드",
        "name": "블루베리주스",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11134,
            "name": "온도",
            "options": [
              {
                "optionId": 110176,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110176,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1235,
        "sourceMenuId": "PK135",
        "category": "주스/에이드",
        "name": "망고주스",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11135,
            "name": "온도",
            "options": [
              {
                "optionId": 110177,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110177,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1236,
        "sourceMenuId": "PK136",
        "category": "주스/에이드",
        "name": "딸기주스",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11136,
            "name": "온도",
            "options": [
              {
                "optionId": 110178,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110178,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1237,
        "sourceMenuId": "PK137",
        "category": "스무디/쉐이크",
        "name": "고구마스무디",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11137,
            "name": "온도",
            "options": [
              {
                "optionId": 110179,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110179,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1238,
        "sourceMenuId": "PK138",
        "category": "스무디/쉐이크",
        "name": "꿀밤스무디",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11138,
            "name": "온도",
            "options": [
              {
                "optionId": 110180,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110180,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1239,
        "sourceMenuId": "PK139",
        "category": "스무디/쉐이크",
        "name": "사과젤리 리치스무디",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11139,
            "name": "온도",
            "options": [
              {
                "optionId": 110181,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110181,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1240,
        "sourceMenuId": "PK140",
        "category": "스무디/쉐이크",
        "name": "사과젤리 복숭아스무디",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11140,
            "name": "온도",
            "options": [
              {
                "optionId": 110182,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110182,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1241,
        "sourceMenuId": "PK141",
        "category": "스무디/쉐이크",
        "name": "사과젤리 청포도스무디",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11141,
            "name": "온도",
            "options": [
              {
                "optionId": 110183,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110183,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 1242,
        "sourceMenuId": "PK142",
        "category": "스무디/쉐이크",
        "name": "자두스무디",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11142,
            "name": "온도",
            "options": [
              {
                "optionId": 110184,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110184,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1243,
        "sourceMenuId": "PK143",
        "category": "스무디/쉐이크",
        "name": "코코넛커피스무디",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11143,
            "name": "온도",
            "options": [
              {
                "optionId": 110185,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110185,
            "sizeOptionId": null,
            "price": 5000
          }
        ]
      },
      {
        "menuId": 1244,
        "sourceMenuId": "PK144",
        "category": "스무디/쉐이크",
        "name": "프로틴쉐이크 바나나",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11144,
            "name": "온도",
            "options": [
              {
                "optionId": 110186,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110186,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1245,
        "sourceMenuId": "PK145",
        "category": "스무디/쉐이크",
        "name": "망고스무디",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11145,
            "name": "온도",
            "options": [
              {
                "optionId": 110187,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110187,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1246,
        "sourceMenuId": "PK146",
        "category": "스무디/쉐이크",
        "name": "플레인요거트스무디",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11146,
            "name": "온도",
            "options": [
              {
                "optionId": 110188,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110188,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1247,
        "sourceMenuId": "PK147",
        "category": "스무디/쉐이크",
        "name": "딸기요거트스무디",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11147,
            "name": "온도",
            "options": [
              {
                "optionId": 110189,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110189,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1248,
        "sourceMenuId": "PK148",
        "category": "스무디/쉐이크",
        "name": "블루베리요거트스무디",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11148,
            "name": "온도",
            "options": [
              {
                "optionId": 110190,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110190,
            "sizeOptionId": null,
            "price": 5300
          }
        ]
      },
      {
        "menuId": 1249,
        "sourceMenuId": "PK149",
        "category": "스무디/쉐이크",
        "name": "밀크쉐이크",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11149,
            "name": "온도",
            "options": [
              {
                "optionId": 110191,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110191,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1250,
        "sourceMenuId": "PK150",
        "category": "스무디/쉐이크",
        "name": "바나나밀크쉐이크",
        "basePrice": 4300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11150,
            "name": "온도",
            "options": [
              {
                "optionId": 110192,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110192,
            "sizeOptionId": null,
            "price": 4300
          }
        ]
      },
      {
        "menuId": 1251,
        "sourceMenuId": "PK151",
        "category": "스무디/쉐이크",
        "name": "바나나커피쉐이크",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11151,
            "name": "온도",
            "options": [
              {
                "optionId": 110193,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110193,
            "sizeOptionId": null,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 1252,
        "sourceMenuId": "PK152",
        "category": "차/흑당버블",
        "name": "생강차",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11152,
            "name": "온도",
            "options": [
              {
                "optionId": 110194,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110195,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110194,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 110195,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 1253,
        "sourceMenuId": "PK153",
        "category": "차/흑당버블",
        "name": "우바홍차",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11153,
            "name": "온도",
            "options": [
              {
                "optionId": 110196,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110197,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110196,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 110197,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1254,
        "sourceMenuId": "PK154",
        "category": "차/흑당버블",
        "name": "자몽블랙티",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11154,
            "name": "온도",
            "options": [
              {
                "optionId": 110198,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110199,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110198,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110199,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1255,
        "sourceMenuId": "PK155",
        "category": "차/흑당버블",
        "name": "레몬블랙티",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11155,
            "name": "온도",
            "options": [
              {
                "optionId": 110200,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110201,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110200,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110201,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1256,
        "sourceMenuId": "PK156",
        "category": "차/흑당버블",
        "name": "사과유자티",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11156,
            "name": "온도",
            "options": [
              {
                "optionId": 110202,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110203,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110202,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 110203,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 1257,
        "sourceMenuId": "PK157",
        "category": "차/흑당버블",
        "name": "대추차",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11157,
            "name": "온도",
            "options": [
              {
                "optionId": 110204,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110205,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110204,
            "sizeOptionId": null,
            "price": 3000
          },
          {
            "tempOptionId": 110205,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 1258,
        "sourceMenuId": "PK158",
        "category": "차/흑당버블",
        "name": "흑당버블라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11158,
            "name": "온도",
            "options": [
              {
                "optionId": 110206,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110206,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 1259,
        "sourceMenuId": "PK159",
        "category": "차/흑당버블",
        "name": "흑당버블카페라떼",
        "basePrice": 4600,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 11159,
            "name": "온도",
            "options": [
              {
                "optionId": 110207,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110207,
            "sizeOptionId": null,
            "price": 4600
          }
        ]
      },
      {
        "menuId": 1260,
        "sourceMenuId": "PK160",
        "category": "차/흑당버블",
        "name": "흑당버블밀크티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11160,
            "name": "온도",
            "options": [
              {
                "optionId": 110208,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110208,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 1261,
        "sourceMenuId": "PK161",
        "category": "차/흑당버블",
        "name": "복숭아 아이스티",
        "basePrice": 2800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11161,
            "name": "온도",
            "options": [
              {
                "optionId": 110209,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110209,
            "sizeOptionId": null,
            "price": 2800
          }
        ]
      },
      {
        "menuId": 1262,
        "sourceMenuId": "PK162",
        "category": "차/흑당버블",
        "name": "빽사이즈 복숭아 아이스티",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11162,
            "name": "온도",
            "options": [
              {
                "optionId": 110210,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110210,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1263,
        "sourceMenuId": "PK163",
        "category": "차/흑당버블",
        "name": "아이스티 망고 추가 (아.망.추)",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11163,
            "name": "온도",
            "options": [
              {
                "optionId": 110211,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110211,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 1264,
        "sourceMenuId": "PK164",
        "category": "차/흑당버블",
        "name": "빽사이즈 아이스티 망고 추가 (아.망.추)",
        "basePrice": 5800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11164,
            "name": "온도",
            "options": [
              {
                "optionId": 110212,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110212,
            "sizeOptionId": null,
            "price": 5800
          }
        ]
      },
      {
        "menuId": 1265,
        "sourceMenuId": "PK165",
        "category": "차/흑당버블",
        "name": "레몬티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11165,
            "name": "온도",
            "options": [
              {
                "optionId": 110213,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110214,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110213,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110214,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1266,
        "sourceMenuId": "PK166",
        "category": "차/흑당버블",
        "name": "자몽티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11166,
            "name": "온도",
            "options": [
              {
                "optionId": 110215,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110216,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110215,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110216,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1267,
        "sourceMenuId": "PK167",
        "category": "차/흑당버블",
        "name": "유자티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11167,
            "name": "온도",
            "options": [
              {
                "optionId": 110217,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110218,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110217,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110218,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1268,
        "sourceMenuId": "PK168",
        "category": "차/흑당버블",
        "name": "깔라만시티",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11168,
            "name": "온도",
            "options": [
              {
                "optionId": 110219,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110220,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110219,
            "sizeOptionId": null,
            "price": 3000
          },
          {
            "tempOptionId": 110220,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 1269,
        "sourceMenuId": "PK169",
        "category": "차/흑당버블",
        "name": "피치우롱스위티",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11169,
            "name": "온도",
            "options": [
              {
                "optionId": 110221,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110222,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110221,
            "sizeOptionId": null,
            "price": 3000
          },
          {
            "tempOptionId": 110222,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 1270,
        "sourceMenuId": "PK170",
        "category": "차/흑당버블",
        "name": "우롱티",
        "basePrice": 2000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11170,
            "name": "온도",
            "options": [
              {
                "optionId": 110223,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110224,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110223,
            "sizeOptionId": null,
            "price": 2000
          },
          {
            "tempOptionId": 110224,
            "sizeOptionId": null,
            "price": 2000
          }
        ]
      },
      {
        "menuId": 1271,
        "sourceMenuId": "PK171",
        "category": "차/흑당버블",
        "name": "페퍼민트티",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11171,
            "name": "온도",
            "options": [
              {
                "optionId": 110225,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110226,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110225,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 110226,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1272,
        "sourceMenuId": "PK172",
        "category": "차/흑당버블",
        "name": "황금캐모마일티",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11172,
            "name": "온도",
            "options": [
              {
                "optionId": 110227,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110228,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110227,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 110228,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 1273,
        "sourceMenuId": "PK173",
        "category": "차/흑당버블",
        "name": "레몬얼그레이티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11173,
            "name": "온도",
            "options": [
              {
                "optionId": 110229,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110230,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110229,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110230,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1274,
        "sourceMenuId": "PK174",
        "category": "차/흑당버블",
        "name": "밀크티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11174,
            "name": "온도",
            "options": [
              {
                "optionId": 110231,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110232,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110231,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 110232,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 1275,
        "sourceMenuId": "PK175",
        "category": "차/흑당버블",
        "name": "쌍화차",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 11175,
            "name": "온도",
            "options": [
              {
                "optionId": 110233,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 110234,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 110233,
            "sizeOptionId": null,
            "price": 3000
          },
          {
            "tempOptionId": 110234,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      }
    ]
  },
  {
    "cafeId": 2,
    "sourceCafeId": "CAFE002",
    "name": "메가MGC커피 가천대역점",
    "address": "경기도 성남시 수정구 성남대로 1334 경원프라자 1층 108호",
    "menus": [
      {
        "menuId": 2101,
        "sourceMenuId": "MG001",
        "category": "커피",
        "name": "하우스밀크 라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21001,
            "name": "온도",
            "options": [
              {
                "optionId": 210001,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210001,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2102,
        "sourceMenuId": "MG002",
        "category": "커피",
        "name": "아메리카노",
        "basePrice": 1700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21002,
            "name": "온도",
            "options": [
              {
                "optionId": 210002,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210003,
                "name": "ICE",
                "extraPrice": 300,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210002,
            "sizeOptionId": null,
            "price": 1700
          },
          {
            "tempOptionId": 210003,
            "sizeOptionId": null,
            "price": 2000
          }
        ]
      },
      {
        "menuId": 2103,
        "sourceMenuId": "MG003",
        "category": "커피",
        "name": "메가리카노",
        "basePrice": 3300,
        "aliases": [
          "대용량"
        ],
        "optionGroups": [
          {
            "groupId": 21003,
            "name": "온도",
            "options": [
              {
                "optionId": 210004,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210004,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2104,
        "sourceMenuId": "MG004",
        "category": "커피",
        "name": "헤이즐넛아메리카노",
        "basePrice": 2700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21004,
            "name": "온도",
            "options": [
              {
                "optionId": 210005,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210006,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210005,
            "sizeOptionId": null,
            "price": 2700
          },
          {
            "tempOptionId": 210006,
            "sizeOptionId": null,
            "price": 2700
          }
        ]
      },
      {
        "menuId": 2105,
        "sourceMenuId": "MG005",
        "category": "커피",
        "name": "바닐라아메리카노",
        "basePrice": 2700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21005,
            "name": "온도",
            "options": [
              {
                "optionId": 210007,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210008,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210007,
            "sizeOptionId": null,
            "price": 2700
          },
          {
            "tempOptionId": 210008,
            "sizeOptionId": null,
            "price": 2700
          }
        ]
      },
      {
        "menuId": 2106,
        "sourceMenuId": "MG006",
        "category": "커피",
        "name": "꿀아메리카노",
        "basePrice": 2700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21006,
            "name": "온도",
            "options": [
              {
                "optionId": 210009,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210010,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210009,
            "sizeOptionId": null,
            "price": 2700
          },
          {
            "tempOptionId": 210010,
            "sizeOptionId": null,
            "price": 2700
          }
        ]
      },
      {
        "menuId": 2107,
        "sourceMenuId": "MG007",
        "category": "커피",
        "name": "카페라떼",
        "basePrice": 2900,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 21007,
            "name": "온도",
            "options": [
              {
                "optionId": 210011,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210012,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210011,
            "sizeOptionId": null,
            "price": 2900
          },
          {
            "tempOptionId": 210012,
            "sizeOptionId": null,
            "price": 2900
          }
        ]
      },
      {
        "menuId": 2108,
        "sourceMenuId": "MG008",
        "category": "커피",
        "name": "카푸치노",
        "basePrice": 2900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21008,
            "name": "온도",
            "options": [
              {
                "optionId": 210013,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210014,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210013,
            "sizeOptionId": null,
            "price": 2900
          },
          {
            "tempOptionId": 210014,
            "sizeOptionId": null,
            "price": 2900
          }
        ]
      },
      {
        "menuId": 2109,
        "sourceMenuId": "MG009",
        "category": "커피",
        "name": "헤이즐넛라떼",
        "basePrice": 3400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21009,
            "name": "온도",
            "options": [
              {
                "optionId": 210015,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210016,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210015,
            "sizeOptionId": null,
            "price": 3400
          },
          {
            "tempOptionId": 210016,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 2110,
        "sourceMenuId": "MG010",
        "category": "커피",
        "name": "바닐라라떼",
        "basePrice": 3400,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 21010,
            "name": "온도",
            "options": [
              {
                "optionId": 210017,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210018,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210017,
            "sizeOptionId": null,
            "price": 3400
          },
          {
            "tempOptionId": 210018,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 2111,
        "sourceMenuId": "MG011",
        "category": "커피",
        "name": "카라멜마끼아또",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21011,
            "name": "온도",
            "options": [
              {
                "optionId": 210019,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210020,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210019,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 210020,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2112,
        "sourceMenuId": "MG012",
        "category": "커피",
        "name": "카페모카",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21012,
            "name": "온도",
            "options": [
              {
                "optionId": 210021,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210022,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210021,
            "sizeOptionId": null,
            "price": 3900
          },
          {
            "tempOptionId": 210022,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2113,
        "sourceMenuId": "MG013",
        "category": "커피",
        "name": "큐브라떼",
        "basePrice": 4200,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21013,
            "name": "온도",
            "options": [
              {
                "optionId": 210023,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210023,
            "sizeOptionId": null,
            "price": 4200
          }
        ]
      },
      {
        "menuId": 2114,
        "sourceMenuId": "MG014",
        "category": "커피",
        "name": "연유라떼",
        "basePrice": 3900,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 21014,
            "name": "온도",
            "options": [
              {
                "optionId": 210024,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210025,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210024,
            "sizeOptionId": null,
            "price": 3900
          },
          {
            "tempOptionId": 210025,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2115,
        "sourceMenuId": "MG015",
        "category": "커피",
        "name": "할메가커피",
        "basePrice": 2300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21015,
            "name": "온도",
            "options": [
              {
                "optionId": 210026,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210026,
            "sizeOptionId": null,
            "price": 2300
          }
        ]
      },
      {
        "menuId": 2116,
        "sourceMenuId": "MG016",
        "category": "커피",
        "name": "왕할메가커피",
        "basePrice": 3400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21016,
            "name": "온도",
            "options": [
              {
                "optionId": 210027,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210027,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 2117,
        "sourceMenuId": "MG017",
        "category": "커피",
        "name": "라이트 바닐라 아몬드라떼",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21017,
            "name": "온도",
            "options": [
              {
                "optionId": 210028,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210028,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2118,
        "sourceMenuId": "MG018",
        "category": "커피",
        "name": "초코젤라또 말차라떼",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21018,
            "name": "온도",
            "options": [
              {
                "optionId": 210029,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210029,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2119,
        "sourceMenuId": "MG019",
        "category": "커피",
        "name": "할메가미숫커피",
        "basePrice": 3100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21019,
            "name": "온도",
            "options": [
              {
                "optionId": 210030,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210030,
            "sizeOptionId": null,
            "price": 3100
          }
        ]
      },
      {
        "menuId": 2120,
        "sourceMenuId": "MG020",
        "category": "커피",
        "name": "헛개리카노",
        "basePrice": 2400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21020,
            "name": "온도",
            "options": [
              {
                "optionId": 210031,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210032,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210031,
            "sizeOptionId": null,
            "price": 2400
          },
          {
            "tempOptionId": 210032,
            "sizeOptionId": null,
            "price": 2400
          }
        ]
      },
      {
        "menuId": 2121,
        "sourceMenuId": "MG021",
        "category": "커피",
        "name": "왕메가카페라떼",
        "basePrice": 4400,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 21021,
            "name": "온도",
            "options": [
              {
                "optionId": 210033,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210033,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2122,
        "sourceMenuId": "MG022",
        "category": "커피",
        "name": "왕메가헛개리카노",
        "basePrice": 3400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21022,
            "name": "온도",
            "options": [
              {
                "optionId": 210034,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210034,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 2123,
        "sourceMenuId": "MG023",
        "category": "디카페인",
        "name": "디카페인 아메리카노",
        "basePrice": 2500,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21023,
            "name": "온도",
            "options": [
              {
                "optionId": 210035,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210036,
                "name": "ICE",
                "extraPrice": 500,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210035,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 210036,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 2124,
        "sourceMenuId": "MG024",
        "category": "디카페인",
        "name": "디카페인 메가리카노",
        "basePrice": 4500,
        "aliases": [
          "대용량"
        ],
        "optionGroups": [
          {
            "groupId": 21024,
            "name": "온도",
            "options": [
              {
                "optionId": 210037,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210037,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 2125,
        "sourceMenuId": "MG025",
        "category": "디카페인",
        "name": "디카페인 꿀아메리카노",
        "basePrice": 3700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21025,
            "name": "온도",
            "options": [
              {
                "optionId": 210038,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210039,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210038,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 210039,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2126,
        "sourceMenuId": "MG026",
        "category": "디카페인",
        "name": "디카페인 헤이즐넛 아메리카노",
        "basePrice": 3700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21026,
            "name": "온도",
            "options": [
              {
                "optionId": 210040,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210041,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210040,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 210041,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2127,
        "sourceMenuId": "MG027",
        "category": "디카페인",
        "name": "디카페인 바닐라 아메리카노",
        "basePrice": 3700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 21027,
            "name": "온도",
            "options": [
              {
                "optionId": 210042,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210043,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210042,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 210043,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2128,
        "sourceMenuId": "MG028",
        "category": "디카페인",
        "name": "디카페인 카페라떼",
        "basePrice": 3900,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 21028,
            "name": "온도",
            "options": [
              {
                "optionId": 210044,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210045,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210044,
            "sizeOptionId": null,
            "price": 3900
          },
          {
            "tempOptionId": 210045,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2129,
        "sourceMenuId": "MG029",
        "category": "디카페인",
        "name": "디카페인 카푸치노",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21029,
            "name": "온도",
            "options": [
              {
                "optionId": 210046,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210047,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210046,
            "sizeOptionId": null,
            "price": 3900
          },
          {
            "tempOptionId": 210047,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2130,
        "sourceMenuId": "MG030",
        "category": "디카페인",
        "name": "디카페인 바닐라라떼",
        "basePrice": 4400,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 21030,
            "name": "온도",
            "options": [
              {
                "optionId": 210048,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210049,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210048,
            "sizeOptionId": null,
            "price": 4400
          },
          {
            "tempOptionId": 210049,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2131,
        "sourceMenuId": "MG031",
        "category": "디카페인",
        "name": "디카페인 헤이즐넛 라떼",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21031,
            "name": "온도",
            "options": [
              {
                "optionId": 210050,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210051,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210050,
            "sizeOptionId": null,
            "price": 4400
          },
          {
            "tempOptionId": 210051,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2132,
        "sourceMenuId": "MG032",
        "category": "디카페인",
        "name": "디카페인 카라멜마끼아또",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21032,
            "name": "온도",
            "options": [
              {
                "optionId": 210052,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210053,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210052,
            "sizeOptionId": null,
            "price": 4700
          },
          {
            "tempOptionId": 210053,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 2133,
        "sourceMenuId": "MG033",
        "category": "디카페인",
        "name": "디카페인 연유라떼",
        "basePrice": 4900,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 21033,
            "name": "온도",
            "options": [
              {
                "optionId": 210054,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210055,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210054,
            "sizeOptionId": null,
            "price": 4900
          },
          {
            "tempOptionId": 210055,
            "sizeOptionId": null,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 2134,
        "sourceMenuId": "MG034",
        "category": "디카페인",
        "name": "디카페인 카페모카",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21034,
            "name": "온도",
            "options": [
              {
                "optionId": 210056,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210057,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210056,
            "sizeOptionId": null,
            "price": 4900
          },
          {
            "tempOptionId": 210057,
            "sizeOptionId": null,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 2135,
        "sourceMenuId": "MG035",
        "category": "디카페인",
        "name": "디카페인 라이트바닐라아몬드라떼",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21035,
            "name": "온도",
            "options": [
              {
                "optionId": 210058,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210058,
            "sizeOptionId": null,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 2136,
        "sourceMenuId": "MG036",
        "category": "디카페인",
        "name": "디카페인 헛개리카노",
        "basePrice": 3400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21036,
            "name": "온도",
            "options": [
              {
                "optionId": 210059,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210060,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210059,
            "sizeOptionId": null,
            "price": 3400
          },
          {
            "tempOptionId": 210060,
            "sizeOptionId": null,
            "price": 3400
          }
        ]
      },
      {
        "menuId": 2137,
        "sourceMenuId": "MG037",
        "category": "디카페인",
        "name": "디카페인 왕메가카페라떼",
        "basePrice": 5900,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 21037,
            "name": "온도",
            "options": [
              {
                "optionId": 210061,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210061,
            "sizeOptionId": null,
            "price": 5900
          }
        ]
      },
      {
        "menuId": 2138,
        "sourceMenuId": "MG038",
        "category": "디카페인",
        "name": "디카페인 왕메가헛개리카노",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21038,
            "name": "온도",
            "options": [
              {
                "optionId": 210062,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210062,
            "sizeOptionId": null,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 2139,
        "sourceMenuId": "MG039",
        "category": "콜드브루",
        "name": "콜드브루라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21039,
            "name": "온도",
            "options": [
              {
                "optionId": 210063,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210064,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210063,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 210064,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 2140,
        "sourceMenuId": "MG040",
        "category": "콜드브루",
        "name": "콜드브루오리지널",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21040,
            "name": "온도",
            "options": [
              {
                "optionId": 210065,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210066,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210065,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 210066,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2141,
        "sourceMenuId": "MG041",
        "category": "콜드브루 디카페인",
        "name": "콜드브루디카페인",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21041,
            "name": "온도",
            "options": [
              {
                "optionId": 210067,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210068,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210067,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 210068,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2142,
        "sourceMenuId": "MG042",
        "category": "콜드브루 디카페인",
        "name": "콜드브루디카페인라떼",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21042,
            "name": "온도",
            "options": [
              {
                "optionId": 210069,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210070,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210069,
            "sizeOptionId": null,
            "price": 4000
          },
          {
            "tempOptionId": 210070,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 2143,
        "sourceMenuId": "MG043",
        "category": "스무디&프라페",
        "name": "딥 초코 체리 프라페",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21043,
            "name": "온도",
            "options": [
              {
                "optionId": 210071,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210071,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2144,
        "sourceMenuId": "MG044",
        "category": "스무디&프라페",
        "name": "밀크쉐이크",
        "basePrice": 2900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21044,
            "name": "온도",
            "options": [
              {
                "optionId": 210072,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210072,
            "sizeOptionId": null,
            "price": 2900
          }
        ]
      },
      {
        "menuId": 2145,
        "sourceMenuId": "MG045",
        "category": "스무디&프라페",
        "name": "플레인퐁크러쉬",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21045,
            "name": "온도",
            "options": [
              {
                "optionId": 210073,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210073,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2146,
        "sourceMenuId": "MG046",
        "category": "스무디&프라페",
        "name": "딸기퐁크러쉬",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21046,
            "name": "온도",
            "options": [
              {
                "optionId": 210074,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210074,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2147,
        "sourceMenuId": "MG047",
        "category": "스무디&프라페",
        "name": "바나나퐁크러쉬",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21047,
            "name": "온도",
            "options": [
              {
                "optionId": 210075,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210075,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2148,
        "sourceMenuId": "MG048",
        "category": "스무디&프라페",
        "name": "딸기쿠키프라페",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21048,
            "name": "온도",
            "options": [
              {
                "optionId": 210076,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210076,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2149,
        "sourceMenuId": "MG049",
        "category": "스무디&프라페",
        "name": "쿠키프라페",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21049,
            "name": "온도",
            "options": [
              {
                "optionId": 210077,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210077,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2150,
        "sourceMenuId": "MG050",
        "category": "스무디&프라페",
        "name": "리얼초코프라페",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21050,
            "name": "온도",
            "options": [
              {
                "optionId": 210078,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210078,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2151,
        "sourceMenuId": "MG051",
        "category": "스무디&프라페",
        "name": "커피프라페",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21051,
            "name": "온도",
            "options": [
              {
                "optionId": 210079,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210079,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2152,
        "sourceMenuId": "MG052",
        "category": "스무디&프라페",
        "name": "녹차프라페",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21052,
            "name": "온도",
            "options": [
              {
                "optionId": 210080,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210080,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2153,
        "sourceMenuId": "MG053",
        "category": "스무디&프라페",
        "name": "민트프라페",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21053,
            "name": "온도",
            "options": [
              {
                "optionId": 210081,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210081,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2154,
        "sourceMenuId": "MG054",
        "category": "스무디&프라페",
        "name": "코코넛커피 스무디",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21054,
            "name": "온도",
            "options": [
              {
                "optionId": 210082,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210082,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 2155,
        "sourceMenuId": "MG055",
        "category": "스무디&프라페",
        "name": "귤 톡톡 젤리 스무디",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21055,
            "name": "온도",
            "options": [
              {
                "optionId": 210083,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210083,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2156,
        "sourceMenuId": "MG056",
        "category": "스무디&프라페",
        "name": "블루베리요거트스무디",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21056,
            "name": "온도",
            "options": [
              {
                "optionId": 210084,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210084,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2157,
        "sourceMenuId": "MG057",
        "category": "스무디&프라페",
        "name": "플레인요거트스무디",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21057,
            "name": "온도",
            "options": [
              {
                "optionId": 210085,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210085,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2158,
        "sourceMenuId": "MG058",
        "category": "스무디&프라페",
        "name": "골드망고스무디",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21058,
            "name": "온도",
            "options": [
              {
                "optionId": 210086,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210086,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2159,
        "sourceMenuId": "MG059",
        "category": "스무디&프라페",
        "name": "망고요거트스무디",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21059,
            "name": "온도",
            "options": [
              {
                "optionId": 210087,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210087,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2160,
        "sourceMenuId": "MG060",
        "category": "스무디&프라페",
        "name": "딸기요거트스무디",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21060,
            "name": "온도",
            "options": [
              {
                "optionId": 210088,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210088,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2161,
        "sourceMenuId": "MG061",
        "category": "음료",
        "name": "무카페인 오르조라떼",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21061,
            "name": "온도",
            "options": [
              {
                "optionId": 210089,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210090,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210089,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 210090,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2162,
        "sourceMenuId": "MG062",
        "category": "음료",
        "name": "딸기라떼",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21062,
            "name": "온도",
            "options": [
              {
                "optionId": 210091,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210091,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2163,
        "sourceMenuId": "MG063",
        "category": "음료",
        "name": "오레오초코라떼",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21063,
            "name": "온도",
            "options": [
              {
                "optionId": 210092,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210092,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2164,
        "sourceMenuId": "MG064",
        "category": "음료",
        "name": "핫초코",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21064,
            "name": "온도",
            "options": [
              {
                "optionId": 210093,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210093,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2165,
        "sourceMenuId": "MG065",
        "category": "음료",
        "name": "아이스초코",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21065,
            "name": "온도",
            "options": [
              {
                "optionId": 210094,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210094,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2166,
        "sourceMenuId": "MG066",
        "category": "음료",
        "name": "토피넛라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21066,
            "name": "온도",
            "options": [
              {
                "optionId": 210095,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210096,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210095,
            "sizeOptionId": null,
            "price": 3800
          },
          {
            "tempOptionId": 210096,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 2167,
        "sourceMenuId": "MG067",
        "category": "음료",
        "name": "로얄밀크티라떼",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21067,
            "name": "온도",
            "options": [
              {
                "optionId": 210097,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210098,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210097,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 210098,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2168,
        "sourceMenuId": "MG068",
        "category": "음료",
        "name": "녹차라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21068,
            "name": "온도",
            "options": [
              {
                "optionId": 210099,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210100,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210099,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 210100,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2169,
        "sourceMenuId": "MG069",
        "category": "음료",
        "name": "곡물라떼",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21069,
            "name": "온도",
            "options": [
              {
                "optionId": 210101,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210102,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210101,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 210102,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2170,
        "sourceMenuId": "MG070",
        "category": "음료",
        "name": "고구마라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21070,
            "name": "온도",
            "options": [
              {
                "optionId": 210103,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210104,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210103,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 210104,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2171,
        "sourceMenuId": "MG071",
        "category": "음료",
        "name": "흑당버블라떼",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21071,
            "name": "온도",
            "options": [
              {
                "optionId": 210105,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210105,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2172,
        "sourceMenuId": "MG072",
        "category": "음료",
        "name": "흑당버블밀크티라떼",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21072,
            "name": "온도",
            "options": [
              {
                "optionId": 210106,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210106,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 2173,
        "sourceMenuId": "MG073",
        "category": "음료",
        "name": "흑당라떼",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21073,
            "name": "온도",
            "options": [
              {
                "optionId": 210107,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210107,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2174,
        "sourceMenuId": "MG074",
        "category": "음료",
        "name": "흑당밀크티라떼",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21074,
            "name": "온도",
            "options": [
              {
                "optionId": 210108,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210108,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2175,
        "sourceMenuId": "MG075",
        "category": "음료",
        "name": "왕메가초코",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21075,
            "name": "온도",
            "options": [
              {
                "optionId": 210109,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210109,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2176,
        "sourceMenuId": "MG076",
        "category": "티",
        "name": "쫀득 모찌 밀크티",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21076,
            "name": "온도",
            "options": [
              {
                "optionId": 210110,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210110,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 2177,
        "sourceMenuId": "MG077",
        "category": "티",
        "name": "매실 모과차",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21077,
            "name": "온도",
            "options": [
              {
                "optionId": 210111,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210112,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210111,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 210112,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2178,
        "sourceMenuId": "MG078",
        "category": "티",
        "name": "저당 골든애플 블랙티",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21078,
            "name": "온도",
            "options": [
              {
                "optionId": 210113,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210113,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2179,
        "sourceMenuId": "MG079",
        "category": "티",
        "name": "왕메가아이스티",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21079,
            "name": "온도",
            "options": [
              {
                "optionId": 210114,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210114,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2180,
        "sourceMenuId": "MG080",
        "category": "티",
        "name": "제로 복숭아 아이스티",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21080,
            "name": "온도",
            "options": [
              {
                "optionId": 210115,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210115,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 2181,
        "sourceMenuId": "MG081",
        "category": "티",
        "name": "복숭아아이스티",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21081,
            "name": "온도",
            "options": [
              {
                "optionId": 210116,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210116,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 2182,
        "sourceMenuId": "MG082",
        "category": "티",
        "name": "사과유자차",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21082,
            "name": "온도",
            "options": [
              {
                "optionId": 210117,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210118,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210117,
            "sizeOptionId": null,
            "price": 3500
          },
          {
            "tempOptionId": 210118,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2183,
        "sourceMenuId": "MG083",
        "category": "티",
        "name": "유자차",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21083,
            "name": "온도",
            "options": [
              {
                "optionId": 210119,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210120,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210119,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 210120,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2184,
        "sourceMenuId": "MG084",
        "category": "티",
        "name": "레몬차",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21084,
            "name": "온도",
            "options": [
              {
                "optionId": 210121,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210122,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210121,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 210122,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2185,
        "sourceMenuId": "MG085",
        "category": "티",
        "name": "자몽차",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21085,
            "name": "온도",
            "options": [
              {
                "optionId": 210123,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210124,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210123,
            "sizeOptionId": null,
            "price": 3300
          },
          {
            "tempOptionId": 210124,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2186,
        "sourceMenuId": "MG086",
        "category": "티",
        "name": "허니자몽블랙티",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21086,
            "name": "온도",
            "options": [
              {
                "optionId": 210125,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210126,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210125,
            "sizeOptionId": null,
            "price": 3700
          },
          {
            "tempOptionId": 210126,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2187,
        "sourceMenuId": "MG087",
        "category": "티",
        "name": "녹차",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21087,
            "name": "온도",
            "options": [
              {
                "optionId": 210127,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210128,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210127,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 210128,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 2188,
        "sourceMenuId": "MG088",
        "category": "티",
        "name": "얼그레이",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21088,
            "name": "온도",
            "options": [
              {
                "optionId": 210129,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210130,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210129,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 210130,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 2189,
        "sourceMenuId": "MG089",
        "category": "티",
        "name": "캐모마일",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21089,
            "name": "온도",
            "options": [
              {
                "optionId": 210131,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210132,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210131,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 210132,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 2190,
        "sourceMenuId": "MG090",
        "category": "티",
        "name": "페퍼민트",
        "basePrice": 2500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21090,
            "name": "온도",
            "options": [
              {
                "optionId": 210133,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210134,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210133,
            "sizeOptionId": null,
            "price": 2500
          },
          {
            "tempOptionId": 210134,
            "sizeOptionId": null,
            "price": 2500
          }
        ]
      },
      {
        "menuId": 2191,
        "sourceMenuId": "MG091",
        "category": "티",
        "name": "상큼 리치티",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21091,
            "name": "온도",
            "options": [
              {
                "optionId": 210135,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 210136,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210135,
            "sizeOptionId": null,
            "price": 3900
          },
          {
            "tempOptionId": 210136,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2192,
        "sourceMenuId": "MG092",
        "category": "티",
        "name": "왕메가사과유자",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21092,
            "name": "온도",
            "options": [
              {
                "optionId": 210137,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210137,
            "sizeOptionId": null,
            "price": 4400
          }
        ]
      },
      {
        "menuId": 2193,
        "sourceMenuId": "MG093",
        "category": "티",
        "name": "유자생강차",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21093,
            "name": "온도",
            "options": [
              {
                "optionId": 210138,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210138,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2194,
        "sourceMenuId": "MG094",
        "category": "에이드",
        "name": "제로 부스트 에이드",
        "basePrice": 3000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21094,
            "name": "온도",
            "options": [
              {
                "optionId": 210139,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210139,
            "sizeOptionId": null,
            "price": 3000
          }
        ]
      },
      {
        "menuId": 2195,
        "sourceMenuId": "MG095",
        "category": "에이드",
        "name": "메가에이드",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21095,
            "name": "온도",
            "options": [
              {
                "optionId": 210140,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210140,
            "sizeOptionId": null,
            "price": 3900
          }
        ]
      },
      {
        "menuId": 2196,
        "sourceMenuId": "MG096",
        "category": "에이드",
        "name": "라임모히또",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21096,
            "name": "온도",
            "options": [
              {
                "optionId": 210141,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210141,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 2197,
        "sourceMenuId": "MG097",
        "category": "에이드",
        "name": "레몬에이드",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21097,
            "name": "온도",
            "options": [
              {
                "optionId": 210142,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210142,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2198,
        "sourceMenuId": "MG098",
        "category": "에이드",
        "name": "블루레몬에이드",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21098,
            "name": "온도",
            "options": [
              {
                "optionId": 210143,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210143,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2199,
        "sourceMenuId": "MG099",
        "category": "에이드",
        "name": "자몽에이드",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21099,
            "name": "온도",
            "options": [
              {
                "optionId": 210144,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210144,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2200,
        "sourceMenuId": "MG100",
        "category": "에이드",
        "name": "청포도에이드",
        "basePrice": 3500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21100,
            "name": "온도",
            "options": [
              {
                "optionId": 210145,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210145,
            "sizeOptionId": null,
            "price": 3500
          }
        ]
      },
      {
        "menuId": 2201,
        "sourceMenuId": "MG101",
        "category": "에이드",
        "name": "체리콜라",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21101,
            "name": "온도",
            "options": [
              {
                "optionId": 210146,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210146,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 2202,
        "sourceMenuId": "MG102",
        "category": "주스",
        "name": "저당 꿀배 XO야쿠르트",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21102,
            "name": "온도",
            "options": [
              {
                "optionId": 210147,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210147,
            "sizeOptionId": null,
            "price": 3700
          }
        ]
      },
      {
        "menuId": 2203,
        "sourceMenuId": "MG103",
        "category": "주스",
        "name": "골드키위주스",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21103,
            "name": "온도",
            "options": [
              {
                "optionId": 210148,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210148,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 2204,
        "sourceMenuId": "MG104",
        "category": "주스",
        "name": "딸기주스",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21104,
            "name": "온도",
            "options": [
              {
                "optionId": 210149,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210149,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 2205,
        "sourceMenuId": "MG105",
        "category": "주스",
        "name": "딸기바나나주스",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 21105,
            "name": "온도",
            "options": [
              {
                "optionId": 210150,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 210150,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      }
    ]
  },
  {
    "cafeId": 3,
    "sourceCafeId": "CAFE003",
    "name": "스타벅스 가천대학교점",
    "address": "경기도 성남시 수정구 성남대로 1342",
    "menus": [
      {
        "menuId": 3101,
        "sourceMenuId": "SB001",
        "category": "따끈따끈 새로 나왔어요",
        "name": "윈터 스카치 바닐라 라떼",
        "basePrice": 6700,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 31001,
            "name": "온도",
            "options": [
              {
                "optionId": 310001,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310002,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31002,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310003,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310004,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310005,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310001,
            "sizeOptionId": 310003,
            "price": 6700
          },
          {
            "tempOptionId": 310002,
            "sizeOptionId": 310003,
            "price": 6700
          },
          {
            "tempOptionId": 310001,
            "sizeOptionId": 310004,
            "price": 7500
          },
          {
            "tempOptionId": 310002,
            "sizeOptionId": 310004,
            "price": 7500
          },
          {
            "tempOptionId": 310001,
            "sizeOptionId": 310005,
            "price": 8300
          },
          {
            "tempOptionId": 310002,
            "sizeOptionId": 310005,
            "price": 8300
          }
        ]
      },
      {
        "menuId": 3102,
        "sourceMenuId": "SB002",
        "category": "따끈따끈 새로 나왔어요",
        "name": "딸기 딜라이트 요거트 블렌디드",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31003,
            "name": "온도",
            "options": [
              {
                "optionId": 310006,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31004,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310007,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310008,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310009,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310006,
            "sizeOptionId": 310007,
            "price": 6500
          },
          {
            "tempOptionId": 310006,
            "sizeOptionId": 310008,
            "price": 7100
          },
          {
            "tempOptionId": 310006,
            "sizeOptionId": 310009,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3103,
        "sourceMenuId": "SB003",
        "category": "따끈따끈 새로 나왔어요",
        "name": "홀리데이 캐모마일 릴렉서",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31005,
            "name": "온도",
            "options": [
              {
                "optionId": 310010,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310011,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31006,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310012,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310013,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310014,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310010,
            "sizeOptionId": 310012,
            "price": 6500
          },
          {
            "tempOptionId": 310011,
            "sizeOptionId": 310012,
            "price": 6500
          },
          {
            "tempOptionId": 310010,
            "sizeOptionId": 310013,
            "price": 7300
          },
          {
            "tempOptionId": 310011,
            "sizeOptionId": 310013,
            "price": 7300
          },
          {
            "tempOptionId": 310010,
            "sizeOptionId": 310014,
            "price": 8100
          },
          {
            "tempOptionId": 310011,
            "sizeOptionId": 310014,
            "price": 8100
          }
        ]
      },
      {
        "menuId": 3104,
        "sourceMenuId": "SB004",
        "category": "따끈따끈 새로 나왔어요",
        "name": "클래식 뱅쇼 히비스커스 티",
        "basePrice": 6700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31007,
            "name": "온도",
            "options": [
              {
                "optionId": 310015,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310016,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31008,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310017,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310015,
            "sizeOptionId": 310017,
            "price": 6700
          },
          {
            "tempOptionId": 310016,
            "sizeOptionId": 310017,
            "price": 6700
          }
        ]
      },
      {
        "menuId": 3105,
        "sourceMenuId": "SB005",
        "category": "따끈따끈 새로 나왔어요",
        "name": "살구 조이풀 메들리 티 라떼",
        "basePrice": 6300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31009,
            "name": "온도",
            "options": [
              {
                "optionId": 310018,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310019,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31010,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310020,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310021,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310022,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310018,
            "sizeOptionId": 310020,
            "price": 6300
          },
          {
            "tempOptionId": 310019,
            "sizeOptionId": 310020,
            "price": 6300
          },
          {
            "tempOptionId": 310018,
            "sizeOptionId": 310021,
            "price": 7100
          },
          {
            "tempOptionId": 310019,
            "sizeOptionId": 310021,
            "price": 7100
          },
          {
            "tempOptionId": 310018,
            "sizeOptionId": 310022,
            "price": 7900
          },
          {
            "tempOptionId": 310019,
            "sizeOptionId": 310022,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3106,
        "sourceMenuId": "SB006",
        "category": "따끈따끈 새로 나왔어요",
        "name": "차이 티 라떼 (HOT)",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31011,
            "name": "온도",
            "options": [
              {
                "optionId": 310023,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31012,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310024,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310025,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310026,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310027,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310023,
            "sizeOptionId": 310024,
            "price": 5300
          },
          {
            "tempOptionId": 310023,
            "sizeOptionId": 310025,
            "price": 6100
          },
          {
            "tempOptionId": 310023,
            "sizeOptionId": 310026,
            "price": 6700
          },
          {
            "tempOptionId": 310023,
            "sizeOptionId": 310027,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3107,
        "sourceMenuId": "SB006",
        "category": "따끈따끈 새로 나왔어요",
        "name": "차이 티 라떼 (ICE)",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31013,
            "name": "온도",
            "options": [
              {
                "optionId": 310028,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31014,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310029,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310030,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310031,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310028,
            "sizeOptionId": 310029,
            "price": 6100
          },
          {
            "tempOptionId": 310028,
            "sizeOptionId": 310030,
            "price": 6700
          },
          {
            "tempOptionId": 310028,
            "sizeOptionId": 310031,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3108,
        "sourceMenuId": "SB007",
        "category": "따끈따끈 새로 나왔어요",
        "name": "헬로키티 토피 초콜릿",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31015,
            "name": "온도",
            "options": [
              {
                "optionId": 310032,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310033,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31016,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310034,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310035,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310036,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310032,
            "sizeOptionId": 310034,
            "price": 6500
          },
          {
            "tempOptionId": 310033,
            "sizeOptionId": 310034,
            "price": 6500
          },
          {
            "tempOptionId": 310032,
            "sizeOptionId": 310035,
            "price": 7300
          },
          {
            "tempOptionId": 310033,
            "sizeOptionId": 310035,
            "price": 7300
          },
          {
            "tempOptionId": 310032,
            "sizeOptionId": 310036,
            "price": 8100
          },
          {
            "tempOptionId": 310033,
            "sizeOptionId": 310036,
            "price": 8100
          }
        ]
      },
      {
        "menuId": 3109,
        "sourceMenuId": "SB008",
        "category": "따끈따끈 새로 나왔어요",
        "name": "스타벅스 딸기 라떼",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31017,
            "name": "온도",
            "options": [
              {
                "optionId": 310037,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31018,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310038,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310039,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310040,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310037,
            "sizeOptionId": 310038,
            "price": 6500
          },
          {
            "tempOptionId": 310037,
            "sizeOptionId": 310039,
            "price": 7300
          },
          {
            "tempOptionId": 310037,
            "sizeOptionId": 310040,
            "price": 8100
          }
        ]
      },
      {
        "menuId": 3110,
        "sourceMenuId": "SB009",
        "category": "에스프레소 / 커피",
        "name": "블랙 글레이즈드 라떼",
        "basePrice": 6700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31019,
            "name": "온도",
            "options": [
              {
                "optionId": 310041,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310042,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31020,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310043,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310044,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310045,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310041,
            "sizeOptionId": 310043,
            "price": 6700
          },
          {
            "tempOptionId": 310042,
            "sizeOptionId": 310043,
            "price": 6700
          },
          {
            "tempOptionId": 310041,
            "sizeOptionId": 310044,
            "price": 7500
          },
          {
            "tempOptionId": 310042,
            "sizeOptionId": 310044,
            "price": 7500
          },
          {
            "tempOptionId": 310041,
            "sizeOptionId": 310045,
            "price": 8300
          },
          {
            "tempOptionId": 310042,
            "sizeOptionId": 310045,
            "price": 8300
          }
        ]
      },
      {
        "menuId": 3111,
        "sourceMenuId": "SB010",
        "category": "에스프레소 / 커피",
        "name": "스타벅스 자몽 허니 에어로카노",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31021,
            "name": "온도",
            "options": [
              {
                "optionId": 310046,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31022,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310047,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310048,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310049,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310046,
            "sizeOptionId": 310047,
            "price": 6100
          },
          {
            "tempOptionId": 310046,
            "sizeOptionId": 310048,
            "price": 6700
          },
          {
            "tempOptionId": 310046,
            "sizeOptionId": 310049,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3112,
        "sourceMenuId": "SB011",
        "category": "에스프레소 / 커피",
        "name": "스타벅스 에어로카노",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31023,
            "name": "온도",
            "options": [
              {
                "optionId": 310050,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31024,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310051,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310052,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310053,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310050,
            "sizeOptionId": 310051,
            "price": 4900
          },
          {
            "tempOptionId": 310050,
            "sizeOptionId": 310052,
            "price": 5500
          },
          {
            "tempOptionId": 310050,
            "sizeOptionId": 310053,
            "price": 6300
          }
        ]
      },
      {
        "menuId": 3113,
        "sourceMenuId": "SB012",
        "category": "에스프레소 / 커피",
        "name": "시그니처 코르타도",
        "basePrice": 5800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31025,
            "name": "온도",
            "options": [
              {
                "optionId": 310054,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31026,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310055,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310054,
            "sizeOptionId": 310055,
            "price": 5800
          }
        ]
      },
      {
        "menuId": 3114,
        "sourceMenuId": "SB013",
        "category": "에스프레소 / 커피",
        "name": "밀크카라멜 라떼",
        "basePrice": 5800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31027,
            "name": "온도",
            "options": [
              {
                "optionId": 310056,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310057,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31028,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310058,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310059,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310060,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310056,
            "sizeOptionId": 310058,
            "price": 5800
          },
          {
            "tempOptionId": 310057,
            "sizeOptionId": 310058,
            "price": 5800
          },
          {
            "tempOptionId": 310056,
            "sizeOptionId": 310059,
            "price": 6400
          },
          {
            "tempOptionId": 310057,
            "sizeOptionId": 310059,
            "price": 6400
          },
          {
            "tempOptionId": 310056,
            "sizeOptionId": 310060,
            "price": 7200
          },
          {
            "tempOptionId": 310057,
            "sizeOptionId": 310060,
            "price": 7200
          }
        ]
      },
      {
        "menuId": 3115,
        "sourceMenuId": "SB014",
        "category": "에스프레소 / 커피",
        "name": "플랫 화이트 (HOT)",
        "basePrice": 5000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31029,
            "name": "온도",
            "options": [
              {
                "optionId": 310061,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31030,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310062,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310063,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310064,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310065,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310061,
            "sizeOptionId": 310062,
            "price": 5000
          },
          {
            "tempOptionId": 310061,
            "sizeOptionId": 310063,
            "price": 5800
          },
          {
            "tempOptionId": 310061,
            "sizeOptionId": 310064,
            "price": 6400
          },
          {
            "tempOptionId": 310061,
            "sizeOptionId": 310065,
            "price": 7200
          }
        ]
      },
      {
        "menuId": 3116,
        "sourceMenuId": "SB014",
        "category": "에스프레소 / 커피",
        "name": "플랫 화이트 (ICE)",
        "basePrice": 5800,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31031,
            "name": "온도",
            "options": [
              {
                "optionId": 310066,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31032,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310067,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310068,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310069,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310066,
            "sizeOptionId": 310067,
            "price": 5800
          },
          {
            "tempOptionId": 310066,
            "sizeOptionId": 310068,
            "price": 6400
          },
          {
            "tempOptionId": 310066,
            "sizeOptionId": 310069,
            "price": 7200
          }
        ]
      },
      {
        "menuId": 3117,
        "sourceMenuId": "SB015",
        "category": "에스프레소 / 커피",
        "name": "카페 아메리카노 (HOT)",
        "basePrice": 3900,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 31033,
            "name": "온도",
            "options": [
              {
                "optionId": 310070,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31034,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310071,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310072,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310073,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310074,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310070,
            "sizeOptionId": 310071,
            "price": 3900
          },
          {
            "tempOptionId": 310070,
            "sizeOptionId": 310072,
            "price": 4700
          },
          {
            "tempOptionId": 310070,
            "sizeOptionId": 310073,
            "price": 5300
          },
          {
            "tempOptionId": 310070,
            "sizeOptionId": 310074,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3118,
        "sourceMenuId": "SB015",
        "category": "에스프레소 / 커피",
        "name": "카페 아메리카노 (ICE)",
        "basePrice": 4700,
        "aliases": [
          "뜨아",
          "아메",
          "아아"
        ],
        "optionGroups": [
          {
            "groupId": 31035,
            "name": "온도",
            "options": [
              {
                "optionId": 310075,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31036,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310076,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310077,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310078,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310075,
            "sizeOptionId": 310076,
            "price": 4700
          },
          {
            "tempOptionId": 310075,
            "sizeOptionId": 310077,
            "price": 5300
          },
          {
            "tempOptionId": 310075,
            "sizeOptionId": 310078,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3119,
        "sourceMenuId": "SB016",
        "category": "에스프레소 / 커피",
        "name": "카페 라떼 (HOT)",
        "basePrice": 4400,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 31037,
            "name": "온도",
            "options": [
              {
                "optionId": 310079,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31038,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310080,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310081,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310082,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310083,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310079,
            "sizeOptionId": 310080,
            "price": 4400
          },
          {
            "tempOptionId": 310079,
            "sizeOptionId": 310081,
            "price": 5200
          },
          {
            "tempOptionId": 310079,
            "sizeOptionId": 310082,
            "price": 5800
          },
          {
            "tempOptionId": 310079,
            "sizeOptionId": 310083,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3120,
        "sourceMenuId": "SB016",
        "category": "에스프레소 / 커피",
        "name": "카페 라떼 (ICE)",
        "basePrice": 5200,
        "aliases": [
          "라떼",
          "아라"
        ],
        "optionGroups": [
          {
            "groupId": 31039,
            "name": "온도",
            "options": [
              {
                "optionId": 310084,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31040,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310085,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310086,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310087,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310084,
            "sizeOptionId": 310085,
            "price": 5200
          },
          {
            "tempOptionId": 310084,
            "sizeOptionId": 310086,
            "price": 5800
          },
          {
            "tempOptionId": 310084,
            "sizeOptionId": 310087,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3121,
        "sourceMenuId": "SB017",
        "category": "에스프레소 / 커피",
        "name": "바닐라 라떼 (HOT)",
        "basePrice": 4400,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 31041,
            "name": "온도",
            "options": [
              {
                "optionId": 310088,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31042,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310089,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310090,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310091,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310092,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310088,
            "sizeOptionId": 310089,
            "price": 4400
          },
          {
            "tempOptionId": 310088,
            "sizeOptionId": 310090,
            "price": 5200
          },
          {
            "tempOptionId": 310088,
            "sizeOptionId": 310091,
            "price": 5800
          },
          {
            "tempOptionId": 310088,
            "sizeOptionId": 310092,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3122,
        "sourceMenuId": "SB017",
        "category": "에스프레소 / 커피",
        "name": "바닐라 라떼 (ICE)",
        "basePrice": 5200,
        "aliases": [
          "아바라"
        ],
        "optionGroups": [
          {
            "groupId": 31043,
            "name": "온도",
            "options": [
              {
                "optionId": 310093,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31044,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310094,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310095,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310096,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310093,
            "sizeOptionId": 310094,
            "price": 5200
          },
          {
            "tempOptionId": 310093,
            "sizeOptionId": 310095,
            "price": 5800
          },
          {
            "tempOptionId": 310093,
            "sizeOptionId": 310096,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3123,
        "sourceMenuId": "SB018",
        "category": "에스프레소 / 커피",
        "name": "스타벅스 돌체 라떼 (HOT)",
        "basePrice": 5300,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 31045,
            "name": "온도",
            "options": [
              {
                "optionId": 310097,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31046,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310098,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310099,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310100,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310101,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310097,
            "sizeOptionId": 310098,
            "price": 5300
          },
          {
            "tempOptionId": 310097,
            "sizeOptionId": 310099,
            "price": 6100
          },
          {
            "tempOptionId": 310097,
            "sizeOptionId": 310100,
            "price": 6700
          },
          {
            "tempOptionId": 310097,
            "sizeOptionId": 310101,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3124,
        "sourceMenuId": "SB018",
        "category": "에스프레소 / 커피",
        "name": "스타벅스 돌체 라떼 (ICE)",
        "basePrice": 6100,
        "aliases": [
          "돌체",
          "연유라떼"
        ],
        "optionGroups": [
          {
            "groupId": 31047,
            "name": "온도",
            "options": [
              {
                "optionId": 310102,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31048,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310103,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310104,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310105,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310102,
            "sizeOptionId": 310103,
            "price": 6100
          },
          {
            "tempOptionId": 310102,
            "sizeOptionId": 310104,
            "price": 6700
          },
          {
            "tempOptionId": 310102,
            "sizeOptionId": 310105,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3125,
        "sourceMenuId": "SB019",
        "category": "에스프레소 / 커피",
        "name": "카페 모카 (HOT)",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31049,
            "name": "온도",
            "options": [
              {
                "optionId": 310106,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31050,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310107,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310108,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310109,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310110,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310106,
            "sizeOptionId": 310107,
            "price": 4900
          },
          {
            "tempOptionId": 310106,
            "sizeOptionId": 310108,
            "price": 5700
          },
          {
            "tempOptionId": 310106,
            "sizeOptionId": 310109,
            "price": 6300
          },
          {
            "tempOptionId": 310106,
            "sizeOptionId": 310110,
            "price": 7100
          }
        ]
      },
      {
        "menuId": 3126,
        "sourceMenuId": "SB019",
        "category": "에스프레소 / 커피",
        "name": "카페 모카 (ICE)",
        "basePrice": 5700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31051,
            "name": "온도",
            "options": [
              {
                "optionId": 310111,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31052,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310112,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310113,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310114,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310111,
            "sizeOptionId": 310112,
            "price": 5700
          },
          {
            "tempOptionId": 310111,
            "sizeOptionId": 310113,
            "price": 6300
          },
          {
            "tempOptionId": 310111,
            "sizeOptionId": 310114,
            "price": 7100
          }
        ]
      },
      {
        "menuId": 3127,
        "sourceMenuId": "SB020",
        "category": "에스프레소 / 커피",
        "name": "카푸치노 (HOT)",
        "basePrice": 4400,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31053,
            "name": "온도",
            "options": [
              {
                "optionId": 310115,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31054,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310116,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310117,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310118,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310119,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310115,
            "sizeOptionId": 310116,
            "price": 4400
          },
          {
            "tempOptionId": 310115,
            "sizeOptionId": 310117,
            "price": 5200
          },
          {
            "tempOptionId": 310115,
            "sizeOptionId": 310118,
            "price": 5800
          },
          {
            "tempOptionId": 310115,
            "sizeOptionId": 310119,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3128,
        "sourceMenuId": "SB020",
        "category": "에스프레소 / 커피",
        "name": "카푸치노 (ICE)",
        "basePrice": 5200,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31055,
            "name": "온도",
            "options": [
              {
                "optionId": 310120,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31056,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310121,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310122,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310123,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310120,
            "sizeOptionId": 310121,
            "price": 5200
          },
          {
            "tempOptionId": 310120,
            "sizeOptionId": 310122,
            "price": 5800
          },
          {
            "tempOptionId": 310120,
            "sizeOptionId": 310123,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3129,
        "sourceMenuId": "SB021",
        "category": "에스프레소 / 커피",
        "name": "카라멜 마키아또 (HOT)",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31057,
            "name": "온도",
            "options": [
              {
                "optionId": 310124,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31058,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310125,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310126,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310127,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310128,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310124,
            "sizeOptionId": 310125,
            "price": 5300
          },
          {
            "tempOptionId": 310124,
            "sizeOptionId": 310126,
            "price": 6100
          },
          {
            "tempOptionId": 310124,
            "sizeOptionId": 310127,
            "price": 6700
          },
          {
            "tempOptionId": 310124,
            "sizeOptionId": 310128,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3130,
        "sourceMenuId": "SB021",
        "category": "에스프레소 / 커피",
        "name": "카라멜 마키아또 (ICE)",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31059,
            "name": "온도",
            "options": [
              {
                "optionId": 310129,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31060,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310130,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310131,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310132,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310129,
            "sizeOptionId": 310130,
            "price": 6100
          },
          {
            "tempOptionId": 310129,
            "sizeOptionId": 310131,
            "price": 6700
          },
          {
            "tempOptionId": 310129,
            "sizeOptionId": 310132,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3131,
        "sourceMenuId": "SB022",
        "category": "에스프레소 / 커피",
        "name": "화이트 초콜릿 모카 (HOT)",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31061,
            "name": "온도",
            "options": [
              {
                "optionId": 310133,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31062,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310134,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310135,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310136,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310137,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310133,
            "sizeOptionId": 310134,
            "price": 5300
          },
          {
            "tempOptionId": 310133,
            "sizeOptionId": 310135,
            "price": 6100
          },
          {
            "tempOptionId": 310133,
            "sizeOptionId": 310136,
            "price": 6700
          },
          {
            "tempOptionId": 310133,
            "sizeOptionId": 310137,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3132,
        "sourceMenuId": "SB022",
        "category": "에스프레소 / 커피",
        "name": "화이트 초콜릿 모카 (ICE)",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31063,
            "name": "온도",
            "options": [
              {
                "optionId": 310138,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31064,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310139,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310140,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310141,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310138,
            "sizeOptionId": 310139,
            "price": 6100
          },
          {
            "tempOptionId": 310138,
            "sizeOptionId": 310140,
            "price": 6700
          },
          {
            "tempOptionId": 310138,
            "sizeOptionId": 310141,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3133,
        "sourceMenuId": "SB023",
        "category": "에스프레소 / 커피",
        "name": "커피 스타벅스 더블 샷",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31065,
            "name": "온도",
            "options": [
              {
                "optionId": 310142,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310142,
            "sizeOptionId": null,
            "price": 5300
          }
        ]
      },
      {
        "menuId": 3134,
        "sourceMenuId": "SB024",
        "category": "에스프레소 / 커피",
        "name": "바닐라 스타벅스 더블 샷",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31066,
            "name": "온도",
            "options": [
              {
                "optionId": 310143,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310143,
            "sizeOptionId": null,
            "price": 5300
          }
        ]
      },
      {
        "menuId": 3135,
        "sourceMenuId": "SB025",
        "category": "에스프레소 / 커피",
        "name": "헤이즐넛 스타벅스 더블 샷",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31067,
            "name": "온도",
            "options": [
              {
                "optionId": 310144,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310144,
            "sizeOptionId": null,
            "price": 5300
          }
        ]
      },
      {
        "menuId": 3136,
        "sourceMenuId": "SB026",
        "category": "에스프레소 / 커피",
        "name": "에스프레소",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31068,
            "name": "온도",
            "options": [
              {
                "optionId": 310145,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31069,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310146,
                "name": "Solo",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310147,
                "name": "Doppio",
                "extraPrice": 800,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310145,
            "sizeOptionId": 310146,
            "price": 3900
          },
          {
            "tempOptionId": 310145,
            "sizeOptionId": 310147,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 3137,
        "sourceMenuId": "SB027",
        "category": "에스프레소 / 커피",
        "name": "에스프레소 마키아또",
        "basePrice": 3900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31070,
            "name": "온도",
            "options": [
              {
                "optionId": 310148,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31071,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310149,
                "name": "Solo",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310150,
                "name": "Doppio",
                "extraPrice": 800,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310148,
            "sizeOptionId": 310149,
            "price": 3900
          },
          {
            "tempOptionId": 310148,
            "sizeOptionId": 310150,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 3138,
        "sourceMenuId": "SB028",
        "category": "에스프레소 / 커피",
        "name": "에스프레소 콘 파나",
        "basePrice": 4100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31072,
            "name": "온도",
            "options": [
              {
                "optionId": 310151,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31073,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310152,
                "name": "Solo",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310153,
                "name": "Doppio",
                "extraPrice": 800,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310151,
            "sizeOptionId": 310152,
            "price": 4100
          },
          {
            "tempOptionId": 310151,
            "sizeOptionId": 310153,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 3139,
        "sourceMenuId": "SB030",
        "category": "콜드 브루",
        "name": "바닐라 아인슈페너 콜드 브루",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31074,
            "name": "온도",
            "options": [
              {
                "optionId": 310154,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31075,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310155,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310156,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310157,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310154,
            "sizeOptionId": 310155,
            "price": 6100
          },
          {
            "tempOptionId": 310154,
            "sizeOptionId": 310156,
            "price": 6700
          },
          {
            "tempOptionId": 310154,
            "sizeOptionId": 310157,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3140,
        "sourceMenuId": "SB031",
        "category": "콜드 브루",
        "name": "프렌치 바닐라 콜드 브루",
        "basePrice": 6300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31076,
            "name": "온도",
            "options": [
              {
                "optionId": 310158,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31077,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310159,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310160,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310161,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310158,
            "sizeOptionId": 310159,
            "price": 6300
          },
          {
            "tempOptionId": 310158,
            "sizeOptionId": 310160,
            "price": 6900
          },
          {
            "tempOptionId": 310158,
            "sizeOptionId": 310161,
            "price": 7700
          }
        ]
      },
      {
        "menuId": 3141,
        "sourceMenuId": "SB032",
        "category": "콜드 브루",
        "name": "바닐라 크림 콜드 브루",
        "basePrice": 6000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31078,
            "name": "온도",
            "options": [
              {
                "optionId": 310162,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31079,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310163,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310164,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310165,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310162,
            "sizeOptionId": 310163,
            "price": 6000
          },
          {
            "tempOptionId": 310162,
            "sizeOptionId": 310164,
            "price": 6600
          },
          {
            "tempOptionId": 310162,
            "sizeOptionId": 310165,
            "price": 7400
          }
        ]
      },
      {
        "menuId": 3142,
        "sourceMenuId": "SB033",
        "category": "콜드 브루",
        "name": "돌체 콜드 브루",
        "basePrice": 6000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31080,
            "name": "온도",
            "options": [
              {
                "optionId": 310166,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31081,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310167,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310168,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310169,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310166,
            "sizeOptionId": 310167,
            "price": 6000
          },
          {
            "tempOptionId": 310166,
            "sizeOptionId": 310168,
            "price": 6800
          },
          {
            "tempOptionId": 310166,
            "sizeOptionId": 310169,
            "price": 7600
          }
        ]
      },
      {
        "menuId": 3143,
        "sourceMenuId": "SB034",
        "category": "콜드 브루",
        "name": "베르가못 콜드 브루",
        "basePrice": 6000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31082,
            "name": "온도",
            "options": [
              {
                "optionId": 310170,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31083,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310171,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310172,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310173,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310170,
            "sizeOptionId": 310171,
            "price": 6000
          },
          {
            "tempOptionId": 310170,
            "sizeOptionId": 310172,
            "price": 6600
          },
          {
            "tempOptionId": 310170,
            "sizeOptionId": 310173,
            "price": 7400
          }
        ]
      },
      {
        "menuId": 3144,
        "sourceMenuId": "SB035",
        "category": "콜드 브루",
        "name": "오트 콜드 브루",
        "basePrice": 6000,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31084,
            "name": "온도",
            "options": [
              {
                "optionId": 310174,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31085,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310175,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310176,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310177,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310174,
            "sizeOptionId": 310175,
            "price": 6000
          },
          {
            "tempOptionId": 310174,
            "sizeOptionId": 310176,
            "price": 6600
          },
          {
            "tempOptionId": 310174,
            "sizeOptionId": 310177,
            "price": 7400
          }
        ]
      },
      {
        "menuId": 3145,
        "sourceMenuId": "SB036",
        "category": "콜드 브루",
        "name": "콜드 브루",
        "basePrice": 5100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31086,
            "name": "온도",
            "options": [
              {
                "optionId": 310178,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31087,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310179,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310180,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310181,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310178,
            "sizeOptionId": 310179,
            "price": 5100
          },
          {
            "tempOptionId": 310178,
            "sizeOptionId": 310180,
            "price": 5700
          },
          {
            "tempOptionId": 310178,
            "sizeOptionId": 310181,
            "price": 6500
          }
        ]
      },
      {
        "menuId": 3146,
        "sourceMenuId": "SB037",
        "category": "오늘의 커피 (브루드 커피)",
        "name": "스위트 밀크 커피",
        "basePrice": 5700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31088,
            "name": "온도",
            "options": [
              {
                "optionId": 310182,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31089,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310183,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310184,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310185,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310182,
            "sizeOptionId": 310183,
            "price": 5700
          },
          {
            "tempOptionId": 310182,
            "sizeOptionId": 310184,
            "price": 6300
          },
          {
            "tempOptionId": 310182,
            "sizeOptionId": 310185,
            "price": 7100
          }
        ]
      },
      {
        "menuId": 3147,
        "sourceMenuId": "SB038",
        "category": "오늘의 커피 (브루드 커피)",
        "name": "브루드 커피 (HOT)",
        "basePrice": 3700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31090,
            "name": "온도",
            "options": [
              {
                "optionId": 310186,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31091,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310187,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310188,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310189,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310190,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310186,
            "sizeOptionId": 310187,
            "price": 3700
          },
          {
            "tempOptionId": 310186,
            "sizeOptionId": 310188,
            "price": 4500
          },
          {
            "tempOptionId": 310186,
            "sizeOptionId": 310189,
            "price": 5100
          },
          {
            "tempOptionId": 310186,
            "sizeOptionId": 310190,
            "price": 5900
          }
        ]
      },
      {
        "menuId": 3148,
        "sourceMenuId": "SB038",
        "category": "오늘의 커피 (브루드 커피)",
        "name": "브루드 커피 (ICE)",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31092,
            "name": "온도",
            "options": [
              {
                "optionId": 310191,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31093,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310192,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310193,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310194,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310191,
            "sizeOptionId": 310192,
            "price": 4500
          },
          {
            "tempOptionId": 310191,
            "sizeOptionId": 310193,
            "price": 5100
          },
          {
            "tempOptionId": 310191,
            "sizeOptionId": 310194,
            "price": 5900
          }
        ]
      },
      {
        "menuId": 3149,
        "sourceMenuId": "SB039",
        "category": "프라푸치노 / 블렌디드",
        "name": "블루베리 딜라이트 요거트 블렌디드",
        "basePrice": 6700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31094,
            "name": "온도",
            "options": [
              {
                "optionId": 310195,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31095,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310196,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310197,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310198,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310195,
            "sizeOptionId": 310196,
            "price": 6700
          },
          {
            "tempOptionId": 310195,
            "sizeOptionId": 310197,
            "price": 7300
          },
          {
            "tempOptionId": 310195,
            "sizeOptionId": 310198,
            "price": 8100
          }
        ]
      },
      {
        "menuId": 3150,
        "sourceMenuId": "SB040",
        "category": "프라푸치노 / 블렌디드",
        "name": "자몽 허니 레몬 블렌디드",
        "basePrice": 6300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31096,
            "name": "온도",
            "options": [
              {
                "optionId": 310199,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31097,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310200,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310201,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310202,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310199,
            "sizeOptionId": 310200,
            "price": 6300
          },
          {
            "tempOptionId": 310199,
            "sizeOptionId": 310201,
            "price": 6900
          },
          {
            "tempOptionId": 310199,
            "sizeOptionId": 310202,
            "price": 7700
          }
        ]
      },
      {
        "menuId": 3151,
        "sourceMenuId": "SB041",
        "category": "프라푸치노 / 블렌디드",
        "name": "더블 에스프레소 칩 프라푸치노",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31098,
            "name": "온도",
            "options": [
              {
                "optionId": 310203,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31099,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310204,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310205,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310206,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310203,
            "sizeOptionId": 310204,
            "price": 6500
          },
          {
            "tempOptionId": 310203,
            "sizeOptionId": 310205,
            "price": 7100
          },
          {
            "tempOptionId": 310203,
            "sizeOptionId": 310206,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3152,
        "sourceMenuId": "SB042",
        "category": "프라푸치노 / 블렌디드",
        "name": "제주 말차 크림 프라푸치노",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31100,
            "name": "온도",
            "options": [
              {
                "optionId": 310207,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31101,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310208,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310209,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310210,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310207,
            "sizeOptionId": 310208,
            "price": 6500
          },
          {
            "tempOptionId": 310207,
            "sizeOptionId": 310209,
            "price": 7100
          },
          {
            "tempOptionId": 310207,
            "sizeOptionId": 310210,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3153,
        "sourceMenuId": "SB043",
        "category": "프라푸치노 / 블렌디드",
        "name": "자바 칩 프라푸치노",
        "basePrice": 6500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31102,
            "name": "온도",
            "options": [
              {
                "optionId": 310211,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31103,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310212,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310213,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310214,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310211,
            "sizeOptionId": 310212,
            "price": 6500
          },
          {
            "tempOptionId": 310211,
            "sizeOptionId": 310213,
            "price": 7100
          },
          {
            "tempOptionId": 310211,
            "sizeOptionId": 310214,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3154,
        "sourceMenuId": "SB044",
        "category": "프라푸치노 / 블렌디드",
        "name": "망고 바나나 블렌디드",
        "basePrice": 6600,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31104,
            "name": "온도",
            "options": [
              {
                "optionId": 310215,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31105,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310216,
                "name": "Grande",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310215,
            "sizeOptionId": 310216,
            "price": 6600
          }
        ]
      },
      {
        "menuId": 3155,
        "sourceMenuId": "SB045",
        "category": "프라푸치노 / 블렌디드",
        "name": "초콜릿 크림 칩 프라푸치노",
        "basePrice": 6200,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31106,
            "name": "온도",
            "options": [
              {
                "optionId": 310217,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31107,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310218,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310219,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310220,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310217,
            "sizeOptionId": 310218,
            "price": 6200
          },
          {
            "tempOptionId": 310217,
            "sizeOptionId": 310219,
            "price": 6800
          },
          {
            "tempOptionId": 310217,
            "sizeOptionId": 310220,
            "price": 7600
          }
        ]
      },
      {
        "menuId": 3156,
        "sourceMenuId": "SB046",
        "category": "프라푸치노 / 블렌디드",
        "name": "카라멜 프라푸치노",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31108,
            "name": "온도",
            "options": [
              {
                "optionId": 310221,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31109,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310222,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310223,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310224,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310221,
            "sizeOptionId": 310222,
            "price": 6100
          },
          {
            "tempOptionId": 310221,
            "sizeOptionId": 310223,
            "price": 6700
          },
          {
            "tempOptionId": 310221,
            "sizeOptionId": 310224,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3157,
        "sourceMenuId": "SB047",
        "category": "프라푸치노 / 블렌디드",
        "name": "에스프레소 프라푸치노",
        "basePrice": 5700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31110,
            "name": "온도",
            "options": [
              {
                "optionId": 310225,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31111,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310226,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310227,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310228,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310225,
            "sizeOptionId": 310226,
            "price": 5700
          },
          {
            "tempOptionId": 310225,
            "sizeOptionId": 310227,
            "price": 6300
          },
          {
            "tempOptionId": 310225,
            "sizeOptionId": 310228,
            "price": 7100
          }
        ]
      },
      {
        "menuId": 3158,
        "sourceMenuId": "SB048",
        "category": "프라푸치노 / 블렌디드",
        "name": "망고 패션 프루트 블렌디드",
        "basePrice": 5600,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31112,
            "name": "온도",
            "options": [
              {
                "optionId": 310229,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31113,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310230,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310231,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310232,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310229,
            "sizeOptionId": 310230,
            "price": 5600
          },
          {
            "tempOptionId": 310229,
            "sizeOptionId": 310231,
            "price": 6200
          },
          {
            "tempOptionId": 310229,
            "sizeOptionId": 310232,
            "price": 7000
          }
        ]
      },
      {
        "menuId": 3159,
        "sourceMenuId": "SB049",
        "category": "티 음료",
        "name": "말차 글레이즈드 티 라떼",
        "basePrice": 6700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31114,
            "name": "온도",
            "options": [
              {
                "optionId": 310233,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310234,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31115,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310235,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310236,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310237,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310233,
            "sizeOptionId": 310235,
            "price": 6700
          },
          {
            "tempOptionId": 310234,
            "sizeOptionId": 310235,
            "price": 6700
          },
          {
            "tempOptionId": 310233,
            "sizeOptionId": 310236,
            "price": 7500
          },
          {
            "tempOptionId": 310234,
            "sizeOptionId": 310236,
            "price": 7500
          },
          {
            "tempOptionId": 310233,
            "sizeOptionId": 310237,
            "price": 8300
          },
          {
            "tempOptionId": 310234,
            "sizeOptionId": 310237,
            "price": 8300
          }
        ]
      },
      {
        "menuId": 3160,
        "sourceMenuId": "SB050",
        "category": "티 음료",
        "name": "호지 글레이즈드 티 라떼",
        "basePrice": 6700,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31116,
            "name": "온도",
            "options": [
              {
                "optionId": 310238,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310239,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31117,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310240,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310241,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310242,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310238,
            "sizeOptionId": 310240,
            "price": 6700
          },
          {
            "tempOptionId": 310239,
            "sizeOptionId": 310240,
            "price": 6700
          },
          {
            "tempOptionId": 310238,
            "sizeOptionId": 310241,
            "price": 7500
          },
          {
            "tempOptionId": 310239,
            "sizeOptionId": 310241,
            "price": 7500
          },
          {
            "tempOptionId": 310238,
            "sizeOptionId": 310242,
            "price": 8300
          },
          {
            "tempOptionId": 310239,
            "sizeOptionId": 310242,
            "price": 8300
          }
        ]
      },
      {
        "menuId": 3161,
        "sourceMenuId": "SB051",
        "category": "티 음료",
        "name": "퓨어 말차",
        "basePrice": 5100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31118,
            "name": "온도",
            "options": [
              {
                "optionId": 310243,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310244,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31119,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310245,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310246,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310247,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310243,
            "sizeOptionId": 310245,
            "price": 5100
          },
          {
            "tempOptionId": 310244,
            "sizeOptionId": 310245,
            "price": 5100
          },
          {
            "tempOptionId": 310243,
            "sizeOptionId": 310246,
            "price": 5700
          },
          {
            "tempOptionId": 310244,
            "sizeOptionId": 310246,
            "price": 5700
          },
          {
            "tempOptionId": 310243,
            "sizeOptionId": 310247,
            "price": 6500
          },
          {
            "tempOptionId": 310244,
            "sizeOptionId": 310247,
            "price": 6500
          }
        ]
      },
      {
        "menuId": 3162,
        "sourceMenuId": "SB052",
        "category": "티 음료",
        "name": "퓨어 호지차",
        "basePrice": 5100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31120,
            "name": "온도",
            "options": [
              {
                "optionId": 310248,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310249,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31121,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310250,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310251,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310252,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310248,
            "sizeOptionId": 310250,
            "price": 5100
          },
          {
            "tempOptionId": 310249,
            "sizeOptionId": 310250,
            "price": 5100
          },
          {
            "tempOptionId": 310248,
            "sizeOptionId": 310251,
            "price": 5700
          },
          {
            "tempOptionId": 310249,
            "sizeOptionId": 310251,
            "price": 5700
          },
          {
            "tempOptionId": 310248,
            "sizeOptionId": 310252,
            "price": 6500
          },
          {
            "tempOptionId": 310249,
            "sizeOptionId": 310252,
            "price": 6500
          }
        ]
      },
      {
        "menuId": 3163,
        "sourceMenuId": "SB053",
        "category": "티 음료",
        "name": "복숭아 핫 티",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31122,
            "name": "온도",
            "options": [
              {
                "optionId": 310253,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31123,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310254,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310255,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310256,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310253,
            "sizeOptionId": 310254,
            "price": 6100
          },
          {
            "tempOptionId": 310253,
            "sizeOptionId": 310255,
            "price": 6700
          },
          {
            "tempOptionId": 310253,
            "sizeOptionId": 310256,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3164,
        "sourceMenuId": "SB054",
        "category": "티 음료",
        "name": "복숭아 아이스 티",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31124,
            "name": "온도",
            "options": [
              {
                "optionId": 310257,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31125,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310258,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310259,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310260,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310257,
            "sizeOptionId": 310258,
            "price": 6100
          },
          {
            "tempOptionId": 310257,
            "sizeOptionId": 310259,
            "price": 6700
          },
          {
            "tempOptionId": 310257,
            "sizeOptionId": 310260,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3165,
        "sourceMenuId": "SB055",
        "category": "티 음료",
        "name": "스타벅스 클래식 밀크 티",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31126,
            "name": "온도",
            "options": [
              {
                "optionId": 310261,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310262,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31127,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310263,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310264,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310265,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310261,
            "sizeOptionId": 310263,
            "price": 6100
          },
          {
            "tempOptionId": 310262,
            "sizeOptionId": 310263,
            "price": 6100
          },
          {
            "tempOptionId": 310261,
            "sizeOptionId": 310264,
            "price": 6700
          },
          {
            "tempOptionId": 310262,
            "sizeOptionId": 310264,
            "price": 6700
          },
          {
            "tempOptionId": 310261,
            "sizeOptionId": 310265,
            "price": 7500
          },
          {
            "tempOptionId": 310262,
            "sizeOptionId": 310265,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3166,
        "sourceMenuId": "SB056",
        "category": "티 음료",
        "name": "제주 말차 라떼 (HOT)",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31128,
            "name": "온도",
            "options": [
              {
                "optionId": 310266,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31129,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310267,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310268,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310269,
                "name": "Grande",
                "extraPrice": 1600,
                "isDefault": false
              },
              {
                "optionId": 310270,
                "name": "Venti",
                "extraPrice": 2400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310266,
            "sizeOptionId": 310267,
            "price": 5300
          },
          {
            "tempOptionId": 310266,
            "sizeOptionId": 310268,
            "price": 6100
          },
          {
            "tempOptionId": 310266,
            "sizeOptionId": 310269,
            "price": 6900
          },
          {
            "tempOptionId": 310266,
            "sizeOptionId": 310270,
            "price": 7700
          }
        ]
      },
      {
        "menuId": 3167,
        "sourceMenuId": "SB056",
        "category": "티 음료",
        "name": "제주 말차 라떼 (ICE)",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31130,
            "name": "온도",
            "options": [
              {
                "optionId": 310271,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31131,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310272,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310273,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310274,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310271,
            "sizeOptionId": 310272,
            "price": 6100
          },
          {
            "tempOptionId": 310271,
            "sizeOptionId": 310273,
            "price": 6900
          },
          {
            "tempOptionId": 310271,
            "sizeOptionId": 310274,
            "price": 7700
          }
        ]
      },
      {
        "menuId": 3168,
        "sourceMenuId": "SB057",
        "category": "티 음료",
        "name": "유자 민트 티",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31132,
            "name": "온도",
            "options": [
              {
                "optionId": 310275,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310276,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31133,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310277,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310278,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310279,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310275,
            "sizeOptionId": 310277,
            "price": 6100
          },
          {
            "tempOptionId": 310276,
            "sizeOptionId": 310277,
            "price": 6100
          },
          {
            "tempOptionId": 310275,
            "sizeOptionId": 310278,
            "price": 6700
          },
          {
            "tempOptionId": 310276,
            "sizeOptionId": 310278,
            "price": 6700
          },
          {
            "tempOptionId": 310275,
            "sizeOptionId": 310279,
            "price": 7500
          },
          {
            "tempOptionId": 310276,
            "sizeOptionId": 310279,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3169,
        "sourceMenuId": "SB058",
        "category": "티 음료",
        "name": "자몽 허니 블랙 티",
        "basePrice": 5900,
        "aliases": [
          "자허블"
        ],
        "optionGroups": [
          {
            "groupId": 31134,
            "name": "온도",
            "options": [
              {
                "optionId": 310280,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310281,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31135,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310282,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310283,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310284,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310280,
            "sizeOptionId": 310282,
            "price": 5900
          },
          {
            "tempOptionId": 310281,
            "sizeOptionId": 310282,
            "price": 5900
          },
          {
            "tempOptionId": 310280,
            "sizeOptionId": 310283,
            "price": 6500
          },
          {
            "tempOptionId": 310281,
            "sizeOptionId": 310283,
            "price": 6500
          },
          {
            "tempOptionId": 310280,
            "sizeOptionId": 310284,
            "price": 7300
          },
          {
            "tempOptionId": 310281,
            "sizeOptionId": 310284,
            "price": 7300
          }
        ]
      },
      {
        "menuId": 3170,
        "sourceMenuId": "SB059",
        "category": "티 음료",
        "name": "제주 녹차",
        "basePrice": 5300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31136,
            "name": "온도",
            "options": [
              {
                "optionId": 310285,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310286,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31137,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310287,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310288,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310285,
            "sizeOptionId": 310287,
            "price": 5300
          },
          {
            "tempOptionId": 310286,
            "sizeOptionId": 310287,
            "price": 5300
          },
          {
            "tempOptionId": 310285,
            "sizeOptionId": 310288,
            "price": 6900
          },
          {
            "tempOptionId": 310286,
            "sizeOptionId": 310288,
            "price": 6900
          }
        ]
      },
      {
        "menuId": 3171,
        "sourceMenuId": "SB060",
        "category": "티 음료",
        "name": "얼 그레이 티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31138,
            "name": "온도",
            "options": [
              {
                "optionId": 310289,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310290,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31139,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310291,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310292,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310289,
            "sizeOptionId": 310291,
            "price": 4500
          },
          {
            "tempOptionId": 310290,
            "sizeOptionId": 310291,
            "price": 4500
          },
          {
            "tempOptionId": 310289,
            "sizeOptionId": 310292,
            "price": 6100
          },
          {
            "tempOptionId": 310290,
            "sizeOptionId": 310292,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3172,
        "sourceMenuId": "SB061",
        "category": "티 음료",
        "name": "잉글리쉬 브렉퍼스트 티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31140,
            "name": "온도",
            "options": [
              {
                "optionId": 310293,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310294,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31141,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310295,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310296,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310293,
            "sizeOptionId": 310295,
            "price": 4500
          },
          {
            "tempOptionId": 310294,
            "sizeOptionId": 310295,
            "price": 4500
          },
          {
            "tempOptionId": 310293,
            "sizeOptionId": 310296,
            "price": 6100
          },
          {
            "tempOptionId": 310294,
            "sizeOptionId": 310296,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3173,
        "sourceMenuId": "SB062",
        "category": "티 음료",
        "name": "유스베리 티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31142,
            "name": "온도",
            "options": [
              {
                "optionId": 310297,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310298,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31143,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310299,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310300,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310297,
            "sizeOptionId": 310299,
            "price": 4500
          },
          {
            "tempOptionId": 310298,
            "sizeOptionId": 310299,
            "price": 4500
          },
          {
            "tempOptionId": 310297,
            "sizeOptionId": 310300,
            "price": 6100
          },
          {
            "tempOptionId": 310298,
            "sizeOptionId": 310300,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3174,
        "sourceMenuId": "SB063",
        "category": "티 음료",
        "name": "히비스커스 블렌드 티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31144,
            "name": "온도",
            "options": [
              {
                "optionId": 310301,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310302,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31145,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310303,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310304,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310301,
            "sizeOptionId": 310303,
            "price": 4500
          },
          {
            "tempOptionId": 310302,
            "sizeOptionId": 310303,
            "price": 4500
          },
          {
            "tempOptionId": 310301,
            "sizeOptionId": 310304,
            "price": 6100
          },
          {
            "tempOptionId": 310302,
            "sizeOptionId": 310304,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3175,
        "sourceMenuId": "SB064",
        "category": "티 음료",
        "name": "민트 블렌드 티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31146,
            "name": "온도",
            "options": [
              {
                "optionId": 310305,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310306,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31147,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310307,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310308,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310305,
            "sizeOptionId": 310307,
            "price": 4500
          },
          {
            "tempOptionId": 310306,
            "sizeOptionId": 310307,
            "price": 4500
          },
          {
            "tempOptionId": 310305,
            "sizeOptionId": 310308,
            "price": 6100
          },
          {
            "tempOptionId": 310306,
            "sizeOptionId": 310308,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3176,
        "sourceMenuId": "SB065",
        "category": "티 음료",
        "name": "캐모마일 블렌드 티",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31148,
            "name": "온도",
            "options": [
              {
                "optionId": 310309,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310310,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": false
              }
            ]
          },
          {
            "groupId": 31149,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310311,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310312,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310309,
            "sizeOptionId": 310311,
            "price": 4500
          },
          {
            "tempOptionId": 310310,
            "sizeOptionId": 310311,
            "price": 4500
          },
          {
            "tempOptionId": 310309,
            "sizeOptionId": 310312,
            "price": 6100
          },
          {
            "tempOptionId": 310310,
            "sizeOptionId": 310312,
            "price": 6100
          }
        ]
      },
      {
        "menuId": 3177,
        "sourceMenuId": "SB066",
        "category": "피지오 / 리프레셔",
        "name": "핑크 피치 리프레셔",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31150,
            "name": "온도",
            "options": [
              {
                "optionId": 310313,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31151,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310314,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310315,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310316,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310313,
            "sizeOptionId": 310314,
            "price": 4900
          },
          {
            "tempOptionId": 310313,
            "sizeOptionId": 310315,
            "price": 5500
          },
          {
            "tempOptionId": 310313,
            "sizeOptionId": 310316,
            "price": 6300
          }
        ]
      },
      {
        "menuId": 3178,
        "sourceMenuId": "SB067",
        "category": "피지오 / 리프레셔",
        "name": "쿨 라임 피지오",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31152,
            "name": "온도",
            "options": [
              {
                "optionId": 310317,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31153,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310318,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310319,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310320,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310317,
            "sizeOptionId": 310318,
            "price": 6100
          },
          {
            "tempOptionId": 310317,
            "sizeOptionId": 310319,
            "price": 6700
          },
          {
            "tempOptionId": 310317,
            "sizeOptionId": 310320,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3179,
        "sourceMenuId": "SB068",
        "category": "피지오 / 리프레셔",
        "name": "피치 딸기 피지오",
        "basePrice": 6100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31154,
            "name": "온도",
            "options": [
              {
                "optionId": 310321,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31155,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310322,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310323,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310324,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310321,
            "sizeOptionId": 310322,
            "price": 6100
          },
          {
            "tempOptionId": 310321,
            "sizeOptionId": 310323,
            "price": 6700
          },
          {
            "tempOptionId": 310321,
            "sizeOptionId": 310324,
            "price": 7500
          }
        ]
      },
      {
        "menuId": 3180,
        "sourceMenuId": "SB069",
        "category": "피지오 / 리프레셔",
        "name": "체리&자두 에너지 피지오",
        "basePrice": 6300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31156,
            "name": "온도",
            "options": [
              {
                "optionId": 310325,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31157,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310326,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310327,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310328,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310325,
            "sizeOptionId": 310326,
            "price": 6300
          },
          {
            "tempOptionId": 310325,
            "sizeOptionId": 310327,
            "price": 7100
          },
          {
            "tempOptionId": 310325,
            "sizeOptionId": 310328,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3181,
        "sourceMenuId": "SB070",
        "category": "피지오 / 리프레셔",
        "name": "라이트 핑크 자몽 피지오",
        "basePrice": 6300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31158,
            "name": "온도",
            "options": [
              {
                "optionId": 310329,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31159,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310330,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310331,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310332,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310329,
            "sizeOptionId": 310330,
            "price": 6300
          },
          {
            "tempOptionId": 310329,
            "sizeOptionId": 310331,
            "price": 7100
          },
          {
            "tempOptionId": 310329,
            "sizeOptionId": 310332,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3182,
        "sourceMenuId": "SB071",
        "category": "피지오 / 리프레셔",
        "name": "딸기 아사이 레모네이드 스타벅스 리프레셔",
        "basePrice": 6300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31160,
            "name": "온도",
            "options": [
              {
                "optionId": 310333,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31161,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310334,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310335,
                "name": "Grande",
                "extraPrice": 800,
                "isDefault": false
              },
              {
                "optionId": 310336,
                "name": "Venti",
                "extraPrice": 1600,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310333,
            "sizeOptionId": 310334,
            "price": 6300
          },
          {
            "tempOptionId": 310333,
            "sizeOptionId": 310335,
            "price": 7100
          },
          {
            "tempOptionId": 310333,
            "sizeOptionId": 310336,
            "price": 7900
          }
        ]
      },
      {
        "menuId": 3183,
        "sourceMenuId": "SB072",
        "category": "기타 (딸기 라떼, 초콜릿 음료)",
        "name": "시그니처 핫 초콜릿",
        "basePrice": 5100,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31162,
            "name": "온도",
            "options": [
              {
                "optionId": 310337,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31163,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310338,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310339,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              },
              {
                "optionId": 310340,
                "name": "Grande",
                "extraPrice": 1400,
                "isDefault": false
              },
              {
                "optionId": 310341,
                "name": "Venti",
                "extraPrice": 2200,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310337,
            "sizeOptionId": 310338,
            "price": 5100
          },
          {
            "tempOptionId": 310337,
            "sizeOptionId": 310339,
            "price": 5900
          },
          {
            "tempOptionId": 310337,
            "sizeOptionId": 310340,
            "price": 6500
          },
          {
            "tempOptionId": 310337,
            "sizeOptionId": 310341,
            "price": 7300
          }
        ]
      },
      {
        "menuId": 3184,
        "sourceMenuId": "SB073",
        "category": "기타 (딸기 라떼, 초콜릿 음료)",
        "name": "아이스 시그니처 초콜릿",
        "basePrice": 5900,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31164,
            "name": "온도",
            "options": [
              {
                "optionId": 310342,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31165,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310343,
                "name": "Tall",
                "extraPrice": 0,
                "isDefault": true
              },
              {
                "optionId": 310344,
                "name": "Grande",
                "extraPrice": 600,
                "isDefault": false
              },
              {
                "optionId": 310345,
                "name": "Venti",
                "extraPrice": 1400,
                "isDefault": false
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310342,
            "sizeOptionId": 310343,
            "price": 5900
          },
          {
            "tempOptionId": 310342,
            "sizeOptionId": 310344,
            "price": 6500
          },
          {
            "tempOptionId": 310342,
            "sizeOptionId": 310345,
            "price": 7300
          }
        ]
      },
      {
        "menuId": 3185,
        "sourceMenuId": "SB074",
        "category": "기타 (딸기 라떼, 초콜릿 음료)",
        "name": "스팀 우유",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31166,
            "name": "온도",
            "options": [
              {
                "optionId": 310346,
                "name": "HOT",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31167,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310347,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310348,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310346,
            "sizeOptionId": 310347,
            "price": 3300
          },
          {
            "tempOptionId": 310346,
            "sizeOptionId": 310348,
            "price": 4100
          }
        ]
      },
      {
        "menuId": 3186,
        "sourceMenuId": "SB075",
        "category": "기타 (딸기 라떼, 초콜릿 음료)",
        "name": "우유",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [
          {
            "groupId": 31168,
            "name": "온도",
            "options": [
              {
                "optionId": 310349,
                "name": "ICE",
                "extraPrice": 0,
                "isDefault": true
              }
            ]
          },
          {
            "groupId": 31169,
            "name": "사이즈",
            "options": [
              {
                "optionId": 310350,
                "name": "Short",
                "extraPrice": 0,
                "isDefault": false
              },
              {
                "optionId": 310351,
                "name": "Tall",
                "extraPrice": 800,
                "isDefault": true
              }
            ]
          }
        ],
        "combinations": [
          {
            "tempOptionId": 310349,
            "sizeOptionId": 310350,
            "price": 3300
          },
          {
            "tempOptionId": 310349,
            "sizeOptionId": 310351,
            "price": 4100
          }
        ]
      },
      {
        "menuId": 3187,
        "sourceMenuId": "SB076",
        "category": "병음료",
        "name": "수박 주스 190ML",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 3188,
        "sourceMenuId": "SB077",
        "category": "병음료",
        "name": "스퀴즈드 오렌지 주스 100ML",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 3189,
        "sourceMenuId": "SB078",
        "category": "병음료",
        "name": "딸기주스 190ML",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 3190,
        "sourceMenuId": "SB079",
        "category": "병음료",
        "name": "유기농 오렌지 100% 주스 190ML",
        "basePrice": 4900,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4900
          }
        ]
      },
      {
        "menuId": 3191,
        "sourceMenuId": "SB080",
        "category": "병음료",
        "name": "햇사과 주스 190ML",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 3192,
        "sourceMenuId": "SB081",
        "category": "병음료",
        "name": "망고주스 190ML",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 3193,
        "sourceMenuId": "SB082",
        "category": "병음료",
        "name": "한라봉주스 190ML",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 3194,
        "sourceMenuId": "SB083",
        "category": "병음료",
        "name": "블루베리 요거트 190ML",
        "basePrice": 4500,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4500
          }
        ]
      },
      {
        "menuId": 3195,
        "sourceMenuId": "SB084",
        "category": "병음료",
        "name": "에비앙 생수(PET)",
        "basePrice": 3300,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 3300
          }
        ]
      },
      {
        "menuId": 3196,
        "sourceMenuId": "SB085",
        "category": "병음료",
        "name": "에비앙 스파클링 330ML",
        "basePrice": 3800,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 3800
          }
        ]
      },
      {
        "menuId": 3197,
        "sourceMenuId": "SB086",
        "category": "병음료",
        "name": "유기농 스파클링 애플 주스 296ML",
        "basePrice": 4800,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4800
          }
        ]
      },
      {
        "menuId": 3198,
        "sourceMenuId": "SB087",
        "category": "병음료",
        "name": "딸기 가득 요거트 190ML",
        "basePrice": 4100,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4100
          }
        ]
      },
      {
        "menuId": 3199,
        "sourceMenuId": "SB088",
        "category": "병음료",
        "name": "케일&사과주스 190ML",
        "basePrice": 4000,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4000
          }
        ]
      },
      {
        "menuId": 3200,
        "sourceMenuId": "SB089",
        "category": "병음료",
        "name": "ABC 클렌즈 190ML",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      },
      {
        "menuId": 3201,
        "sourceMenuId": "SB090",
        "category": "병음료",
        "name": "케일 클렌즈 190ML",
        "basePrice": 4700,
        "aliases": [],
        "optionGroups": [],
        "combinations": [
          {
            "tempOptionId": null,
            "sizeOptionId": null,
            "price": 4700
          }
        ]
      }
    ]
  }
];

/** 모집글의 카페명(예: '메가MGC커피 가천대역점', '빽다방 성남가천대역점', '스타벅스 가천대학교점')으로 메뉴 목록 조회 */
export function findMenusByCafeName(cafeName: string): CatalogMenu[] {
  const normalized = cafeName.replace(/\s+/g, '').toLowerCase();
  const exact = CAFE_CATALOG.find((c) => c.name.replace(/\s+/g, '').toLowerCase() === normalized);
  if (exact) return exact.menus;

  const brandKeywords = ['빽다방', '메가', '스타벅스'];
  for (const kw of brandKeywords) {
    if (normalized.includes(kw)) {
      const matched = CAFE_CATALOG.find((c) => c.name.includes(kw));
      if (matched) return matched.menus;
    }
  }
  return [];
}

/** 선택된 온도/사이즈 옵션 ID 조합에 해당하는 정확한 판매가 계산 */
export function resolveCombinationPrice(
  menu: CatalogMenu,
  tempOptionId: number | null,
  sizeOptionId: number | null,
): number {
  const exact = menu.combinations.find(
    (c) => (c.tempOptionId ?? null) === tempOptionId && (c.sizeOptionId ?? null) === sizeOptionId,
  );
  if (exact) return exact.price;

  let extra = 0;
  for (const g of menu.optionGroups) {
    for (const o of g.options) {
      if (o.optionId === tempOptionId || o.optionId === sizeOptionId) {
        extra += o.extraPrice;
      }
    }
  }
  return menu.basePrice + extra;
}
